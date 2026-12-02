package com.idris.kumanda;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * adb shell (app_process) ile shell yetkisiyle çalışır. Yerel TCP üzerinden gelen
 * komutları gerçek tuş olayı olarak enjekte eder: "d kod" (bas), "r kod" (tekrar), "u kod" (bırak).
 */
public final class KeyServer {
    public static final int PORT = 5556;
    public static final int VERSION = 1;

    private static Object inputManager;
    private static Method injectMethod;
    private static long downTime;
    private static int repeatCount;
    private static String token = "";

    public static void main(String[] args) {
        try {
            token = args.length > 0 ? args[0] : "";
            Class<?> c = Class.forName("android.hardware.input.InputManager");
            inputManager = c.getMethod("getInstance").invoke(null);
            injectMethod = c.getMethod("injectInputEvent", InputEvent.class, int.class);

            ServerSocket ss = null;
            for (int i = 0; i < 15 && ss == null; i++) {
                try {
                    ServerSocket t = new ServerSocket();
                    t.setReuseAddress(true);
                    t.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT));
                    ss = t;
                } catch (Exception e) {
                    Thread.sleep(300);
                }
            }
            if (ss == null) throw new RuntimeException("bind failed");
            while (true) {
                final Socket s = ss.accept();
                new Thread(new Runnable() {
                    public void run() { serve(s); }
                }).start();
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }

    private static void serve(Socket s) {
        try {
            s.setTcpNoDelay(true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
            OutputStream out = s.getOutputStream();
            boolean authed = false;
            String line;
            while ((line = in.readLine()) != null) {
                String[] p = line.split(" ");
                String cmd = p[0];
                String reply;
                if (cmd.equals("v")) {
                    if (p.length > 1 && p[1].equals(token)) {
                        authed = true;
                        reply = String.valueOf(VERSION);
                    } else {
                        break;
                    }
                } else if (!authed) {
                    break;
                } else if (cmd.equals("q")) {
                    out.write("ok\n".getBytes());
                    out.flush();
                    System.exit(0);
                    return;
                } else {
                    int code = Integer.parseInt(p[1]);
                    reply = handleKey(cmd, code) ? "ok" : "err";
                }
                out.write((reply + "\n").getBytes());
                out.flush();
            }
        } catch (Throwable ignored) {
        } finally {
            try { s.close(); } catch (Throwable ignored) { }
        }
    }

    private static synchronized boolean handleKey(String cmd, int code) {
        try {
            if (cmd.equals("d")) {
                downTime = SystemClock.uptimeMillis();
                repeatCount = 0;
                return inject(KeyEvent.ACTION_DOWN, code, 0, 0);
            }
            if (cmd.equals("r")) {
                repeatCount++;
                return inject(KeyEvent.ACTION_DOWN, code, repeatCount,
                        repeatCount == 1 ? KeyEvent.FLAG_LONG_PRESS : 0);
            }
            if (cmd.equals("u")) {
                return inject(KeyEvent.ACTION_UP, code, 0, 0);
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
        return false;
    }

    private static boolean inject(int action, int code, int repeat, int flags) throws Exception {
        long now = SystemClock.uptimeMillis();
        KeyEvent e = new KeyEvent(downTime, now, action, code, repeat, 0, -1, 0, flags,
                InputDevice.SOURCE_KEYBOARD);
        Object r = injectMethod.invoke(inputManager, e, 0);
        return r instanceof Boolean && ((Boolean) r);
    }
}
