package fr.kainovaii.netmap.app.network;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Discovers the hosts of a private IPv4 network from the machine the app runs on: a parallel sweep (which also makes
 * the kernel fill its ARP table) then /proc/net/arp for the MAC addresses (Linux). One scan at a time, in the
 * background; the UI polls snapshot().
 * Only private ranges (10/8, 172.16/12, 192.168/16) between /22 and /30: this is not a public port scanner.
 */
public final class NetworkScanner
{
    public record Found(String ip, String mac, String host) {}

    public record Snapshot(boolean running, String cidr, int done, int total, List<Found> found, String error)
    {
        public int percent() { return total == 0 ? 0 : Math.min(100, done * 100 / total); }
    }

    private static final Object LOCK = new Object();
    private static volatile boolean running;
    private static volatile String cidr = "";
    private static volatile String error = "";
    private static final AtomicInteger DONE = new AtomicInteger();
    private static volatile int total;
    private static volatile List<Found> found = List.of();

    private NetworkScanner() {}

    public static Snapshot snapshot()
    {
        return new Snapshot(running, cidr, DONE.get(), total, found, error);
    }

    /** Starts a scan in the background; returns an error message, or null when it started. */
    public static String start(String input)
    {
        long[] range;
        try { range = parse(input); }
        catch (IllegalArgumentException e) { return e.getMessage(); }

        synchronized (LOCK)
        {
            if (running) return "A scan is already running";
            running = true;
        }
        cidr = input.trim();
        error = "";
        found = List.of();
        DONE.set(0);
        total = (int) (range[1] - range[0] + 1);

        Thread t = new Thread(() -> {
            try { sweep(range[0], range[1]); }
            catch (Exception e) { error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
            finally { running = false; }
        }, "netmap-scan");
        t.setDaemon(true);
        t.start();
        return null;
    }

    /** The /24 (or smaller) network of this machine, used as the default value of the form. */
    public static String defaultCidr()
    {
        try
        {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces()))
            {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses())
                {
                    if (!(ia.getAddress() instanceof Inet4Address a) || !a.isSiteLocalAddress()) continue;
                    int prefix = Math.max(24, ia.getNetworkPrefixLength());
                    long ip = toLong(a.getAddress());
                    long mask = prefix == 0 ? 0 : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
                    return fromLong(ip & mask) + "/" + prefix;
                }
            }
        }
        catch (Exception ignored) {}
        return "192.168.1.0/24";
    }

    // ───────────────────────── internals ─────────────────────────

    private static void sweep(long first, long last) throws Exception
    {
        ExecutorService pool = Executors.newFixedThreadPool(48);
        Map<String, Found> hits = new HashMap<>();
        try
        {
            List<Future<String>> jobs = new ArrayList<>();
            for (long ip = first; ip <= last; ip++)
            {
                final String addr = fromLong(ip);
                jobs.add(pool.submit((Callable<String>) () -> {
                    try { return InetAddress.getByName(addr).isReachable(350) ? addr : null; }
                    catch (Exception e) { return null; }
                    finally { DONE.incrementAndGet(); }
                }));
            }
            for (Future<String> f : jobs)
            {
                String ip = f.get();
                if (ip != null) hits.put(ip, new Found(ip, "", ""));
            }

            // hosts that dropped the probe but answered ARP are on the LAN too
            Map<String, String> arp = readArp();
            for (Map.Entry<String, String> e : arp.entrySet())
            {
                long v = toLong(InetAddress.getByName(e.getKey()).getAddress());
                if (v >= first && v <= last) hits.putIfAbsent(e.getKey(), new Found(e.getKey(), "", ""));
            }

            // names (reverse DNS, 1 s max each) and MAC addresses
            Map<String, Future<String>> names = new HashMap<>();
            for (String ip : hits.keySet())
            {
                names.put(ip, pool.submit(() -> {
                    String n = InetAddress.getByName(ip).getCanonicalHostName();
                    return n.equals(ip) ? "" : n;
                }));
            }
            List<Found> out = new ArrayList<>();
            for (Map.Entry<String, Found> e : hits.entrySet())
            {
                String host = "";
                try { host = names.get(e.getKey()).get(1, TimeUnit.SECONDS); } catch (Exception ignored) {}
                out.add(new Found(e.getKey(), arp.getOrDefault(e.getKey(), ""), host));
            }
            out.sort(Comparator.comparingLong(f -> {
                try { return toLong(InetAddress.getByName(f.ip()).getAddress()); } catch (Exception e) { return 0L; }
            }));
            found = out;
        }
        finally
        {
            pool.shutdownNow();
        }
    }

    /** ip -> mac for the complete entries of the ARP table. */
    private static Map<String, String> readArp()
    {
        Map<String, String> out = new HashMap<>();
        try
        {
            List<String> lines = Files.readAllLines(Path.of("/proc/net/arp"));
            for (int i = 1; i < lines.size(); i++)
            {
                String[] c = lines.get(i).trim().split("\\s+");
                if (c.length < 4 || !c[2].equals("0x2") || c[3].equals("00:00:00:00:00:00")) continue;
                out.put(c[0], c[3].toLowerCase());
            }
        }
        catch (Exception ignored) {}
        return out;
    }

    /** "192.168.1.0/24" -> {first host, last host} as longs, or IllegalArgumentException with a readable message. */
    static long[] parse(String input)
    {
        String s = input == null ? "" : input.trim();
        String[] p = s.split("/");
        if (p.length != 2) throw new IllegalArgumentException("Use the form 192.168.1.0/24");
        int prefix;
        try { prefix = Integer.parseInt(p[1]); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Use the form 192.168.1.0/24"); }
        if (prefix < 22 || prefix > 30) throw new IllegalArgumentException("Prefix must be between /22 and /30");

        InetAddress base;
        try { base = InetAddress.getByName(p[0]); }
        catch (Exception e) { throw new IllegalArgumentException("Invalid network address"); }
        if (!(base instanceof Inet4Address) || !p[0].matches("\\d{1,3}(\\.\\d{1,3}){3}"))
            throw new IllegalArgumentException("Only IPv4 networks are supported");
        if (!base.isSiteLocalAddress()) throw new IllegalArgumentException("Only private networks can be scanned (10.x, 172.16-31.x, 192.168.x)");

        long mask = (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        long net = toLong(base.getAddress()) & mask;
        long broadcast = net | (~mask & 0xFFFFFFFFL);
        return new long[]{net + 1, broadcast - 1};
    }

    private static long toLong(byte[] b)
    {
        return ((b[0] & 0xFFL) << 24) | ((b[1] & 0xFFL) << 16) | ((b[2] & 0xFFL) << 8) | (b[3] & 0xFFL);
    }

    private static String fromLong(long v)
    {
        return ((v >> 24) & 255) + "." + ((v >> 16) & 255) + "." + ((v >> 8) & 255) + "." + (v & 255);
    }
}
