package com.justinelouise.krypton;

import java.io.*;
import java.util.concurrent.*;

/** A process on a pseudo-terminal, through the bundled pty helper. */
final class Pty {
    interface Listener {
        void onOutput(String text);
        void onExit();
    }

    private final Process process;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private volatile boolean closed;

    Pty(String helper, ProcessBuilder pb, final Listener l) throws IOException {
        pb.command().add(0, helper);
        process = pb.start();
        new Thread(new Runnable() {
            @Override public void run() {
                try (Reader r = new InputStreamReader(process.getInputStream(), "UTF-8")) {
                    char[] b = new char[4096];
                    int n;
                    while ((n = r.read(b)) != -1) l.onOutput(new String(b, 0, n));
                } catch (IOException ignored) {
                }
                if (!closed) l.onExit();
            }
        }).start();
    }

    void write(String s) {
        try {
            byte[] b = s.getBytes("UTF-8");
            for (int i = 0; i < b.length; i += 4096) send(0, b, i, Math.min(4096, b.length - i));
        } catch (UnsupportedEncodingException ignored) {
        }
    }

    void resize(int rows, int cols) {
        send(1, new byte[] {(byte) (rows >> 8), (byte) rows, (byte) (cols >> 8), (byte) cols}, 0, 4);
    }

    private void send(final int type, final byte[] b, final int off, final int len) {
        if (closed) return;
        writer.execute(new Runnable() {
            @Override public void run() {
                try {
                    OutputStream o = process.getOutputStream();
                    o.write(new byte[] {(byte) type, (byte) (len >> 8), (byte) len});
                    o.write(b, off, len);
                    o.flush();
                } catch (IOException ignored) {
                }
            }
        });
    }

    void close() {
        closed = true;
        writer.shutdown();
        try {
            process.getOutputStream().close();   // the helper sees EOF and hangs up
        } catch (IOException ignored) {
        }
    }
}
