package fr.kainovaii.netmap.app.components;

import com.obsidian.core.database.DB;
import com.obsidian.core.livecomponents.annotations.Action;
import com.obsidian.core.livecomponents.annotations.LiveComponentImpl;
import com.obsidian.core.livecomponents.annotations.State;
import com.obsidian.core.livecomponents.core.LiveComponent;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.models.StatusEvent;
import fr.kainovaii.netmap.app.network.Availability;
import fr.kainovaii.netmap.app.network.DeviceKind;
import fr.kainovaii.netmap.app.network.HostStatus;
import fr.kainovaii.netmap.app.repository.DeviceRepository;
import fr.kainovaii.netmap.app.repository.StatusEventRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Public status page content: devices marked "public" with their current state, 24 h timeline, uptime and
 * recent incidents. Reads only: no auth, no actions change anything.
 */
@LiveComponentImpl
public class StatusBoard extends LiveComponent
{
    private static final int MAX_INCIDENTS = 10;

    @State private int tick = 0;

    private final DeviceRepository devices = new DeviceRepository();
    private final StatusEventRepository events = new StatusEventRepository();

    @Action
    public void refresh() { tick++; }

    private List<Device> publics() { return DB.withConnection(() -> devices.findAllPublic()); }

    /** "operational", "down" (one or more offline), "unknown" (nothing checked yet). */
    public String getOverall()
    {
        boolean anyKnown = false, anyDown = false;
        for (Device d : publics())
        {
            if (!d.isMonitored() || d.getIp().isEmpty()) continue;
            String s = HostStatus.of(d.getIp());
            if (!"unknown".equals(s)) anyKnown = true;
            if ("down".equals(s)) anyDown = true;
        }
        return !anyKnown ? "unknown" : anyDown ? "down" : "operational";
    }

    public int getDownCount()
    {
        int n = 0;
        for (Device d : publics())
        {
            if (d.isMonitored() && !d.getIp().isEmpty() && "down".equals(HostStatus.of(d.getIp()))) n++;
        }
        return n;
    }

    public String getUpdatedAt() { return Availability.when(System.currentTimeMillis()); }

    /** Services on the page: [{name, kind, status, badge, up24, up7, timeline}]. */
    public List<Map<String, Object>> getServices()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Device d : publics())
        {
            String status = d.isMonitored() && !d.getIp().isEmpty() ? HostStatus.of(d.getIp()) : "none";
            List<StatusEvent> evs = DB.withConnection(() -> events.forDevice(d.id()));
            Availability.Stats day = Availability.stats(evs, now, Availability.DAY);
            Availability.Stats week = Availability.stats(evs, now, 7 * Availability.DAY);

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", d.getName());
            m.put("badge", DeviceKind.of(d.getKind()).badge);
            m.put("kind", DeviceKind.of(d.getKind()).label);
            m.put("note", d.getNote());
            m.put("status", status);
            m.put("hasHistory", !evs.isEmpty());
            m.put("up24", Availability.percent(day.percent()));
            m.put("up7", Availability.percent(week.percent()));
            m.put("timeline", evs.isEmpty() ? List.of() : Availability.timeline(evs, now));
            out.add(m);
        }
        return out;
    }

    /** Recent incidents on public devices: [{when, device, up, duration}]. */
    public List<Map<String, Object>> getIncidents()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<Long, String> publicNames = new LinkedHashMap<>();
        for (Device d : publics()) publicNames.put(d.id(), d.getName());
        if (publicNames.isEmpty()) return out;

        List<StatusEvent> all = DB.withConnection(() -> events.findAll());
        Map<Long, StatusEvent> previous = new java.util.HashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (StatusEvent e : all)
        {
            String name = publicNames.get(e.deviceId());
            StatusEvent prev = previous.put(e.deviceId(), e);
            if (name == null) continue;
            boolean up = "up".equals(e.getStatus());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("when", Availability.when(e.ts()));
            m.put("device", name);
            m.put("up", up);
            boolean recovery = up && prev != null && "down".equals(prev.getStatus());
            m.put("recovery", recovery);
            m.put("duration", recovery ? Availability.duration(e.ts() - prev.ts()) : "");
            rows.add(m);
        }
        for (int i = rows.size() - 1; i >= 0 && out.size() < MAX_INCIDENTS; i--) out.add(rows.get(i));
        return out;
    }

    public boolean isHasServices() { return !publics().isEmpty(); }

    @Override
    public String template() { return "components/status-board.html"; }
}
