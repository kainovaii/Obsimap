package fr.kainovaii.netmap.app.network;

import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reachability cache keyed by a target string ("ping:IP", "tcp:IP:PORT", "http:URL"): three ways to check a service,
 * all run in the background (the UI only reads the cache). A key is re-checked at most every REFRESH_MS.
 *
 * For ping targets the old fallback stays: TCP probe on common ports, and a refused TCP connection also counts as "up".
 */
public final class HostStatus
{
    public record State(boolean up, long latencyMs, long at, String method) {}

    private static final long REFRESH_MS = 8_000;
    private static final int[] PING_FALLBACK_PORTS = {22, 80, 443, 53, 445, 8006, 8080, 3389, 7};
    private static final Pattern TIME = Pattern.compile("time[=<]([0-9.]+)");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    private static final ConcurrentHashMap<String, State> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(8, daemon("netmap-check"));

    private HostStatus() {}

    private static java.util.concurrent.ThreadFactory daemon(String name)
    {
        return r -> { Thread t = new Thread(r, name); t.setDaemon(true); return t; };
    }

    /** Schedules a check for every key whose last result is older than the refresh delay. */
    public static void refresh(Collection<String> keys)
    {
        long now = System.currentTimeMillis();
        for (String k : keys)
        {
            if (k == null || k.isBlank()) continue;
            State s = CACHE.get(k);
            if (s != null && now - s.at() < REFRESH_MS) continue;
            if (!IN_FLIGHT.add(k)) continue;
            POOL.submit(() -> {
                try { CACHE.put(k, dispatch(k)); }
                catch (Throwable t) { CACHE.put(k, new State(false, -1, System.currentTimeMillis(), "check failed: " + t.getClass().getSimpleName())); }
                finally { IN_FLIGHT.remove(k); }
            });
        }
    }

    public static String of(String key)
    {
        if (key == null || key.isBlank()) return "none";
        State s = CACHE.get(key);
        return s == null ? "unknown" : s.up() ? "up" : "down";
    }

    public static long latency(String key)
    {
        State s = key == null ? null : CACHE.get(key);
        return s == null ? -1 : s.latencyMs();
    }

    public static long at(String key)
    {
        State s = key == null ? null : CACHE.get(key);
        return s == null ? 0 : s.at();
    }

    public static String detail(String key)
    {
        State s = key == null ? null : CACHE.get(key);
        return s == null ? "" : s.method();
    }

    // ───────────────────────── dispatch ─────────────────────────

    private static State dispatch(String key)
    {
        if (key.startsWith("http:")) return http(key.substring(5));
        if (key.startsWith("tcp:")) return tcp(key.substring(4));
        return pingWithFallback(key.startsWith("ping:") ? key.substring(5) : key);
    }

    private static State http(String url)
    {
        long t0 = System.currentTimeMillis();
        try
        {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "Obsimap/1.0 status-check")
                    .GET()
                    .build();
            HttpResponse<Void> res = HTTP.send(req, HttpResponse.BodyHandlers.discarding());
            long ms = Math.max(1, System.currentTimeMillis() - t0);
            boolean up = res.statusCode() / 100 == 2;
            return new State(up, ms, t0, "http " + res.statusCode());
        }
        catch (Exception e)
        {
            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getClass().getSimpleName() + ": " + e.getMessage();
            if (why.length() > 70) why = why.substring(0, 70);
            return new State(false, -1, System.currentTimeMillis(), why);
        }
    }

    private static State tcp(String hostAndPort)
    {
        int c = hostAndPort.lastIndexOf(':');
        if (c <= 0) return new State(false, -1, System.currentTimeMillis(), "bad tcp target");
        String host = hostAndPort.substring(0, c);
        int port;
        try { port = Integer.parseInt(hostAndPort.substring(c + 1)); }
        catch (NumberFormatException e) { return new State(false, -1, System.currentTimeMillis(), "bad tcp port"); }
        return openPort(host, port, false);
    }

    private static State pingWithFallback(String host)
    {
        long t0 = System.currentTimeMillis();
        String[] ping = runPing(host);
        if ("ok".equals(ping[0])) return new State(true, Long.parseLong(ping[1]), t0, "ping");
        for (int p : PING_FALLBACK_PORTS)
        {
            State s = openPort(host, p, true);
            if (s.up()) return new State(true, s.latencyMs(), System.currentTimeMillis(), s.method());
        }
        return new State(false, -1, System.currentTimeMillis(), "no answer (" + ping[2] + ", no TCP reply)");
    }

    /** Connects to a port. countRefused = refused/reset means the host is up (ping fallback). */
    private static State openPort(String host, int port, boolean countRefused)
    {
        long t0 = System.currentTimeMillis();
        try (Socket s = new Socket())
        {
            s.connect(new InetSocketAddress(host, port), 700);
            return new State(true, Math.max(1, System.currentTimeMillis() - t0), t0, "tcp " + port);
        }
        catch (ConnectException refused)
        {
            String m = String.valueOf(refused.getMessage()).toLowerCase(Locale.ROOT);
            boolean alive = countRefused && (m.contains("refused") || m.contains("reset"));
            return new State(alive, alive ? Math.max(1, System.currentTimeMillis() - t0) : -1, t0,
                    alive ? "tcp " + port + " (refused)" : "tcp " + port + " refused");
        }
        catch (Exception e)
        {
            return new State(false, -1, t0, "tcp " + port + ": " + e.getClass().getSimpleName());
        }
    }

    private static String[] runPing(String host)
    {
        try
        {
            Process p = new ProcessBuilder("ping", "-c", "1", "-W", "2", host).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes());
            if (!p.waitFor(5, TimeUnit.SECONDS)) { p.destroyForcibly(); return new String[]{"fail", "-1", "ping timed out"}; }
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
        catch (java.io.IOException e) { return new String[]{"fail", "-1", "ping not installed"}; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return new String[]{"fail", "-1", "interrupted"}; }
    }
}
