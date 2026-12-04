package com.boltfaster.app;

import java.io.*;
import java.net.*;
import java.util.concurrent.*;

/** Local proxy that resolves host names with the chosen DNS-over-HTTPS server. */
class DnsProxy {
    static volatile String doh = ""; // empty = system DNS
    private final ExecutorService pool = Executors.newCachedThreadPool();

    int start() throws IOException {
        ServerSocket server = new ServerSocket(0, 100, InetAddress.getByName("127.0.0.1"));
        pool.execute(() -> {
            while (true) {
                try {
                    Socket s = server.accept();
                    pool.execute(() -> handle(s));
                } catch (IOException e) { return; }
            }
        });
        return server.getLocalPort();
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) != -1 && c != '\n') {
            if (c != '\r') b.append((char) c);
            if (b.length() > 32768) throw new IOException("Header too long");
        }
        return b.toString();
    }

    private void handle(Socket client) {
        try (Socket c = client; Socket remote = new Socket()) {
            InputStream in = new BufferedInputStream(c.getInputStream());
            String[] req = line(in).split(" ");
            if (req.length < 3) return;
            boolean tunnel = req[0].equals("CONNECT");
            URI uri = new URI(tunnel ? "https://" + req[1] : req[1].replace("|", "%7C").replace("{", "%7B").replace("}", "%7D"));
            int port = uri.getPort() != -1 ? uri.getPort() : (tunnel ? 443 : 80);
            StringBuilder headers = new StringBuilder();
            String h;
            while (!(h = line(in)).isEmpty()) {
                String l = h.toLowerCase();
                if (!l.startsWith("proxy-") && !l.startsWith("connection:")) headers.append(h).append("\r\n");
            }
            remote.connect(new InetSocketAddress(resolve(uri.getHost()), port), 15000);
            OutputStream out = remote.getOutputStream();
            if (tunnel) {
                c.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes());
            } else {
                String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
                if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
                boolean upgrade = headers.toString().toLowerCase().contains("upgrade:");
                out.write((req[0] + " " + path + " " + req[2] + "\r\n" + headers
                        + "Connection: " + (upgrade ? "Upgrade" : "close") + "\r\n\r\n").getBytes("ISO-8859-1"));
            }
            pool.execute(() -> pipe(in, remote));
            pipe(remote.getInputStream(), c);
        } catch (Exception ignored) { }
    }

    private static void pipe(InputStream in, Socket to) {
        try {
            byte[] buf = new byte[16384];
            int n;
            OutputStream out = to.getOutputStream();
            while ((n = in.read(buf)) != -1) { out.write(buf, 0, n); out.flush(); }
            to.shutdownOutput();
        } catch (IOException ignored) { }
    }

    private static InetAddress resolve(String host) throws IOException {
        if (doh.isEmpty() || host.matches("[0-9.]+") || host.contains(":")) return InetAddress.getByName(host);
        ByteArrayOutputStream q = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(q);
        d.writeShort(0); d.writeShort(0x0100); d.writeShort(1); d.writeShort(0); d.writeShort(0); d.writeShort(0);
        for (String label : IDN.toASCII(host).split("\\.")) { d.writeByte(label.length()); d.writeBytes(label); }
        d.writeByte(0); d.writeShort(1); d.writeShort(1); // A record (IPv4)

        HttpURLConnection h = (HttpURLConnection) new URL(doh).openConnection(Proxy.NO_PROXY);
        h.setConnectTimeout(8000);
        h.setReadTimeout(8000);
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/dns-message");
        h.setRequestProperty("Accept", "application/dns-message");
        try (OutputStream o = h.getOutputStream()) { o.write(q.toByteArray()); }
        ByteArrayOutputStream res = new ByteArrayOutputStream();
        try (InputStream i = h.getInputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = i.read(buf)) != -1) res.write(buf, 0, n);
        }
        DataInputStream r = new DataInputStream(new ByteArrayInputStream(res.toByteArray()));
        r.readInt();
        int questions = r.readUnsignedShort(), answers = r.readUnsignedShort();
        r.readInt();
        for (int i = 0; i < questions; i++) { skipName(r); r.readInt(); }
        for (int i = 0; i < answers; i++) {
            skipName(r);
            int type = r.readUnsignedShort();
            r.readUnsignedShort(); r.readInt();
            byte[] data = new byte[r.readUnsignedShort()];
            r.readFully(data);
            if (type == 1 && data.length == 4) return InetAddress.getByAddress(host, data);
        }
        throw new UnknownHostException(host);
    }

    private static void skipName(DataInputStream r) throws IOException {
        int len;
        while ((len = r.readUnsignedByte()) != 0) {
            if ((len & 0xC0) == 0xC0) { r.readUnsignedByte(); return; }
            r.skipBytes(len);
        }
    }
}
