package fr.kainovaii.netmap.app.network;

import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reachability of the monitored devices, checked in the background (the map only reads the cache, so a render never
 * waits for the network). A host is re-checked at most every REFRESH_MS.
 *
 * A host is UP when ANY of these answers: ping; a TCP connection on a common port; a refused TCP connection (a reset
 * means the host is alive, only a firewall dropping packets stays silent). So a machine that blocks ICMP, or an app
 * running without the right to send ping, still shows up. The method that answered is kept for the panel.
 */
public final class HostStatus
{
    public record State(boolean up, long latencyMs, long at, String method) {}

    private static final long REFRESH_MS = 8_000;
    private static final int[] PORTS = {22, 80, 443, 53, 445, 8006, 8080, 3389, 7};
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.:_-]{0,251}");
    private static final Pattern TIME = Pattern.compile("time[=<]([0-9.]+)");

    private static final ConcurrentHashMap<String, State> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(8, daemon("netmap-ping"));
    private static final ExecutorService PROBES = Executors.newFixedThreadPool(24, daemon("netmap-probe"));

    private HostStatus() {}

    private static java.util.concurrent.ThreadFactory daemon(String name)
    {
        return r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        };
    }

    /** Schedules a check for every host whose last result is older than the refresh delay. */
    public static void refresh(Collection<String> hosts)
    {
        long now = System.currentTimeMillis();
        for (String h : hosts)
        {
            if (h == null || !HOST.matcher(h).matches()) continue;
            State s = CACHE.get(h);
            if (s != null && now - s.at() < REFRESH_MS) continue;
            if (!IN_FLIGHT.add(h)) continue;
            POOL.submit(() -> {
                try { CACHE.put(h, check(h)); }
                catch (Throwable t) { CACHE.put(h, new State(false, -1, System.currentTimeMillis(), "check failed: " + t.getClass().getSimpleName())); }
                finally { IN_FLIGHT.remove(h); }
            });
        }
    }

    /** "up", "down" or "unknown" (never checked yet). */
    public static String of(String host)
    {
        State s = host == null ? null : CACHE.get(host);
        return s == null ? "unknown" : s.up() ? "up" : "down";
    }

    public static long latency(String host)
    {
        State s = host == null ? null : CACHE.get(host);
        return s == null ? -1 : s.latencyMs();
    }

    /** When the cached result was produced (epoch ms), 0 if never checked. */
    public static long at(String host)
    {
        State s = host == null ? null : CACHE.get(host);
        return s == null ? 0 : s.at();
    }

    /** What answered (or why nothing did), for the side panel. */
    public static String detail(String host)
    {
        State s = host == null ? null : CACHE.get(host);
        return s == null ? "" : s.method();
    }

    // ───────────────────────── checks ─────────────────────────

    private static State check(String host)
    {
        String pingNote;
        long t0 = System.currentTimeMillis();
        String[] ping = ping(host);                       // {ok|fail, latency, note}
        if ("ok".equals(ping[0])) return new State(true, Long.parseLong(ping[1]), t0, "ping");
        pingNote = ping[2];

        State tcp = tcp(host);
        if (tcp.up()) return new State(true, tcp.latencyMs(), System.currentTimeMillis(), tcp.method());

        return new State(false, -1, System.currentTimeMillis(), "no answer (" + pingNote + ", no TCP reply)");
    }

    /** {"ok"|"fail", latencyMs, note}. */
    private static String[] ping(String host)
    {
        try
        {
            Process p = new ProcessBuilder("ping", "-c", "1", "-W", "2", host).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes());
            if (!p.waitFor(5, TimeUnit.SECONDS))
            {
                p.destroyForcibly();
                return new String[]{"fail", "-1", "ping timed out"};
            }
            if (p.exitValue() == 0)
            {
                Matcher m = TIME.matcher(out.toLowerCase(Locale.ROOT));
                long ms = m.find() ? Math.max(1, Math.round(Double.parseDouble(m.group(1)))) : 1;
                return new String[]{"ok", String.valueOf(ms), ""};
            }
            String first = out.lines().map(String::trim).filter(l -> !l.isEmpty()).reduce((a, b) -> b).orElse("");
            String note = out.toLowerCase(Locale.ROOT).contains("not permitted") ? "ping not allowed for this user"
                    : first.isEmpty() ? "ping failed" : "ping: " + (first.length() > 60 ? first.substring(0, 60) : first);
            return new String[]{"fail", "-1", note};
        }
        catch (java.io.IOException e)
        {
            return new String[]{"fail", "-1", "ping not installed"};
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            return new String[]{"fail", "-1", "interrupted"};
        }
    }

    /** Connects to common ports in parallel: open or refused = alive. */
    private static State tcp(String host)
    {
        List<Future<State>> jobs = new ArrayList<>();
        for (int port : PORTS)
        {
            jobs.add(PROBES.submit(() -> {
                long t0 = System.currentTimeMillis();
                try (Socket s = new Socket())
                {
                    s.connect(new InetSocketAddress(host, port), 700);
                    return new State(true, Math.max(1, System.currentTimeMillis() - t0), t0, "tcp " + port);
                }
                catch (ConnectException refused)
                {
                    String m = String.valueOf(refused.getMessage()).toLowerCase(Locale.ROOT);
                    boolean reset = m.contains("refused") || m.contains("reset");
                    return new State(reset, Math.max(1, System.currentTimeMillis() - t0), t0, "tcp " + port + " (refused)");
                }
                catch (Exception e)
                {
                    return new State(false, -1, t0, "");
                }
            }));
        }
        State best = new State(false, -1, 0, "");
        for (Future<State> f : jobs)
        {
            try
            {
                State s = f.get(3, TimeUnit.SECONDS);
                if (s.up() && (!best.up() || s.latencyMs() < best.latencyMs())) best = s;
            }
            catch (Exception ignored) {}
        }
        return best;
    }
}
