package fr.kainovaii.netmap.app.network;

import com.obsidian.core.database.DB;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.models.StatusEvent;
import fr.kainovaii.netmap.app.repository.DeviceRepository;
import fr.kainovaii.netmap.app.repository.StatusEventRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs in the background whether or not a page is open: checks the monitored devices, records every confirmed
 * up / down change and sends the alert. A device is declared down only after NETMAP_DOWN_AFTER failed checks in a row
 * (default 3), so one lost packet does not page anyone; it is declared up again on the first answer.
 *
 *   NETMAP_CHECK_SECONDS=10      delay between two rounds
 *   NETMAP_DOWN_AFTER=3          failed checks before "down"
 *   NETMAP_RETENTION_DAYS=90     history kept
 *   NETMAP_ALERT_WEBHOOK=        Discord / Slack / Mattermost webhook URL (see Alerts)
 */
public final class Monitor
{
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static final DeviceRepository DEVICES = new DeviceRepository();
    private static final StatusEventRepository EVENTS = new StatusEventRepository();

    private static final class Track
    {
        String confirmed;     // "up" | "down" | null = nothing recorded yet
        int fails;
        long lastAt;          // timestamp of the last check result already counted
        long confirmedAt;
    }

    private static final Map<Long, Track> TRACKS = new HashMap<>();
    private static long lastPrune = 0;

    private Monitor() {}

    /** Idempotent: call it once at boot (the controller does), or from your Main. */
    public static void start()
    {
        if (!STARTED.compareAndSet(false, true)) return;
        ScheduledExecutorService ses = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "netmap-monitor");
            t.setDaemon(true);
            return t;
        });
        int period = Math.max(5, NetmapEnv.getInt("NETMAP_CHECK_SECONDS", 10));
        ses.scheduleWithFixedDelay(() -> {
            try { round(); }
            catch (Throwable t) { System.err.println("[netmap] monitor round failed: " + t); }
        }, 5, period, TimeUnit.SECONDS);
    }

    private static void round()
    {
        List<Device> devices = DB.withConnection(() -> DEVICES.findAll());
        List<String> keys = new ArrayList<>();
        for (Device d : devices)
        {
            String k = Checks.keyOf(d);
            if (!k.isEmpty()) keys.add(k);
        }
        HostStatus.refresh(keys);

        int downAfter = Math.max(1, NetmapEnv.getInt("NETMAP_DOWN_AFTER", 3));
        for (Device d : devices)
        {
            String key = Checks.keyOf(d);
            if (key.isEmpty()) continue;
            String status = HostStatus.of(key);
            long at = HostStatus.at(key);
            if ("unknown".equals(status)) continue;

            Track t = TRACKS.computeIfAbsent(d.id(), id -> {
                Track nt = new Track();
                StatusEvent last = DB.withConnection(() -> EVENTS.lastOf(id));
                if (last != null) { nt.confirmed = last.getStatus(); nt.confirmedAt = last.ts(); }
                return nt;
            });
            if (at <= t.lastAt) continue;           // this result was already counted
            t.lastAt = at;

            if ("up".equals(status))
            {
                t.fails = 0;
                if (!"up".equals(t.confirmed)) confirm(d, t, "up", HostStatus.detail(d.getIp()), at);
            }
            else
            {
                t.fails++;
                if (t.fails >= downAfter && !"down".equals(t.confirmed)) confirm(d, t, "down", HostStatus.detail(d.getIp()), at);
            }
        }

        long now = System.currentTimeMillis();
        if (now - lastPrune > Availability.DAY)
        {
            lastPrune = now;
            long keep = Math.max(1, NetmapEnv.getInt("NETMAP_RETENTION_DAYS", 90)) * Availability.DAY;
            DB.withConnection(() -> { EVENTS.prune(now - keep); return null; });
        }
    }

    private static void confirm(Device d, Track t, String status, String detail, long at)
    {
        String previous = t.confirmed;
        long previousAt = t.confirmedAt;
        t.confirmed = status;
        t.confirmedAt = at;
        DB.withConnection(() -> EVENTS.record(d.id(), status, at, detail));

        String who = d.getName() + (d.getIp().isEmpty() ? "" : " (" + d.getIp() + ")");
        if ("down".equals(status))
        {
            Alerts.send("[DOWN] " + who + " is not answering" + (detail.isEmpty() ? "" : " - " + detail));
        }
        else if ("down".equals(previous))
        {
            Alerts.send("[UP] " + who + " is back after " + Availability.duration(at - previousAt));
        }
        // first observation of a device that is up: recorded, nothing to say
    }
}
