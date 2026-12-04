package fr.kainovaii.netmap.app.components;

import com.obsidian.core.database.DB;
import com.obsidian.core.livecomponents.annotations.Action;
import com.obsidian.core.livecomponents.annotations.LiveComponentImpl;
import com.obsidian.core.livecomponents.annotations.State;
import com.obsidian.core.livecomponents.core.LiveComponent;
import com.obsidian.core.security.auth.Auth;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.models.StatusEvent;
import fr.kainovaii.netmap.app.network.Alerts;
import fr.kainovaii.netmap.app.network.Availability;
import fr.kainovaii.netmap.app.repository.DeviceRepository;
import fr.kainovaii.netmap.app.repository.StatusEventRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Latest up / down events of every device, plus the state of the alert webhook (with a test button). */
@LiveComponentImpl
public class EventLog extends LiveComponent
{
    private static final int MAX = 20;

    @State private int tick = 0;
    @State private String notice = "";

    private final DeviceRepository devices = new DeviceRepository();
    private final StatusEventRepository events = new StatusEventRepository();

    private static boolean allowed()
    {
        try { return Auth.user() != null; }
        catch (Exception e) { return false; }
    }

    @Action
    public void refresh() { tick++; }

    @Action
    public void testAlert()
    {
        if (!allowed()) return;
        if (!Alerts.configured()) { notice = "No webhook: set NETMAP_ALERT_WEBHOOK in the .env and restart."; return; }
        Alerts.send("[TEST] Netmap alert test");
        notice = "Test sent, check your channel.";
    }

    public String getNotice() { return notice; }
    public boolean isAlertsOn() { return Alerts.configured(); }
    public String getAlertState() { return Alerts.lastStatus(); }

    /** Newest first: [{when, device, up, detail, duration}]. duration = how long the device was down before an "up" event. */
    public List<Map<String, Object>> getEntries()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!allowed()) return out;

        Map<Long, String> names = new HashMap<>();
        for (Device d : DB.withConnection(() -> devices.findAll())) names.put(d.id(), d.getName());

        List<StatusEvent> all = DB.withConnection(() -> events.findAll());    // oldest first
        Map<Long, StatusEvent> previous = new HashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (StatusEvent e : all)
        {
            String name = names.get(e.deviceId());
            StatusEvent prev = previous.put(e.deviceId(), e);
            if (name == null) continue;                      // device deleted
            boolean up = "up".equals(e.getStatus());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("when", Availability.when(e.ts()));
            m.put("device", name);
            m.put("up", up);
            m.put("detail", e.getDetail());
            boolean recovery = up && prev != null && "down".equals(prev.getStatus());
            m.put("recovery", recovery);
            m.put("duration", recovery ? Availability.duration(e.ts() - prev.ts()) : "");
            rows.add(m);
        }
        for (int i = rows.size() - 1; i >= 0 && out.size() < MAX; i--) out.add(rows.get(i));
        return out;
    }

    @Override
    public String template() { return "components/event-log.html"; }
}
