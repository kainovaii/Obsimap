package fr.kainovaii.netmap.app.network;

import fr.kainovaii.netmap.app.models.StatusEvent;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Uptime figures and the 24 h timeline of a device, computed from its status events. */
public final class Availability
{
    public static final long HOUR = 3_600_000L, DAY = 24 * HOUR;
    private static final int BUCKETS = 48;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault());

    public record Stats(double percent, long downMs, int outages, String current, long sinceMs) {}

    private Availability() {}

    /** events: the device's events, oldest first. percent is -1 when there is no data in the window. */
    public static Stats stats(List<StatusEvent> events, long now, long window)
    {
        long from = now - window, observed = 0, down = 0;
        int outages = 0;
        for (int i = 0; i < events.size(); i++)
        {
            StatusEvent e = events.get(i);
            long start = Math.max(e.ts(), from);
            long end = i + 1 < events.size() ? events.get(i + 1).ts() : now;
            if ("down".equals(e.getStatus()) && e.ts() >= from) outages++;
            if (end <= start) continue;
            observed += end - start;
            if ("down".equals(e.getStatus())) down += end - start;
        }
        StatusEvent last = events.isEmpty() ? null : events.get(events.size() - 1);
        double pct = observed <= 0 ? -1 : 100.0 * (observed - down) / observed;
        return new Stats(pct, down, outages, last == null ? "" : last.getStatus(), last == null ? 0 : now - last.ts());
    }

    /** 48 half-hour segments, oldest first: [{cls, label}]. down wins over up inside a segment. */
    public static List<Map<String, Object>> timeline(List<StatusEvent> events, long now)
    {
        long step = DAY / BUCKETS, from = now - DAY;
        List<Map<String, Object>> out = new ArrayList<>();
        for (int b = 0; b < BUCKETS; b++)
        {
            long bs = from + b * step, be = bs + step;
            long upMs = 0, downMs = 0;
            for (int i = 0; i < events.size(); i++)
            {
                StatusEvent e = events.get(i);
                long s = Math.max(e.ts(), bs);
                long en = Math.min(i + 1 < events.size() ? events.get(i + 1).ts() : now, be);
                if (en <= s) continue;
                if ("down".equals(e.getStatus())) downMs += en - s; else upMs += en - s;
            }
            String state = downMs > 0 ? "down" : upMs > 0 ? "up" : "none";
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("cls", switch (state) { case "down" -> "bg-red-500"; case "up" -> "bg-emerald-500/80"; default -> "bg-zinc-800"; });
            m.put("label", WHEN.format(Instant.ofEpochMilli(bs)) + " · " + state);
            out.add(m);
        }
        return out;
    }

    public static String percent(double p) { return p < 0 ? "—" : String.format("%.2f%%", p); }

    public static String when(long ts) { return WHEN.format(Instant.ofEpochMilli(ts)); }

    /** 4m 12s, 3h 05m, 2d 4h. */
    public static String duration(long ms)
    {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + "s";
        long m = s / 60;
        if (m < 60) return m + "m " + String.format("%02d", s % 60) + "s";
        long h = m / 60;
        if (h < 24) return h + "h " + String.format("%02d", m % 60) + "m";
        return (h / 24) + "d " + (h % 24) + "h";
    }
}
