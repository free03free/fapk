package org.verasend;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Looks for the veraDroid admin page on the phone's local network. */
class Finder {
    /** Addresses (ip:port) whose start page mentions VeraDroid. No PIN is sent. */
    static List<String> search(int port) throws Exception {
        Set<String> prefixes = new LinkedHashSet<>();
        for (NetworkInterface net : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!net.isUp() || net.isLoopback() || !(net.getName().startsWith("wlan") || net.getName().startsWith("ap"))) continue;
            for (InetAddress address : Collections.list(net.getInetAddresses())) {
                if (!(address instanceof Inet4Address) || !address.isSiteLocalAddress()) continue;
                String ip = address.getHostAddress();
                prefixes.add(ip.substring(0, ip.lastIndexOf('.') + 1));
            }
        }
        List<String> found = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(48);
        for (String prefix : prefixes)
            for (int i = 1; i < 255; i++) {
                String host = prefix + i + ":" + port;
                pool.execute(() -> { if (isVera(host)) found.add(host); });
            }
        pool.shutdown();
        pool.awaitTermination(40, TimeUnit.SECONDS);
        pool.shutdownNow();
        return new ArrayList<>(found);
    }

    private static boolean isVera(String host) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("http://" + host + "/").openConnection();
            c.setConnectTimeout(700);
            c.setReadTimeout(2500);
            c.setInstanceFollowRedirects(false);
            try (BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                String line;
                for (int i = 0; i < 400 && (line = in.readLine()) != null; i++)
                    if (line.toLowerCase(Locale.ROOT).contains("veradroid")) return true;
            }
        } catch (IOException ignored) {}
        return false;
    }
}
