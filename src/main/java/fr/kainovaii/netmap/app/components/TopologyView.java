package fr.kainovaii.netmap.app.components;

import com.obsidian.core.database.DB;
import com.obsidian.core.livecomponents.annotations.Action;
import com.obsidian.core.livecomponents.annotations.LiveComponentImpl;
import com.obsidian.core.livecomponents.annotations.State;
import com.obsidian.core.livecomponents.core.LiveComponent;
import com.obsidian.core.security.auth.Auth;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.models.Link;
import fr.kainovaii.netmap.app.models.StatusEvent;
import fr.kainovaii.netmap.app.network.Availability;
import fr.kainovaii.netmap.app.network.Checks;
import fr.kainovaii.netmap.app.network.DeviceKind;
import fr.kainovaii.netmap.app.network.HostStatus;
import fr.kainovaii.netmap.app.network.TopologyLayout;
import fr.kainovaii.netmap.app.repository.DeviceRepository;
import fr.kainovaii.netmap.app.repository.LinkRepository;
import fr.kainovaii.netmap.app.repository.StatusEventRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The network map (server-rendered SVG) and its read-only side panel: what the selected device is, how it is doing,
 * and the links it has. Editing lives on its own page (/devices/:id), so the panel stays readable.
 */
@LiveComponentImpl
public class TopologyView extends LiveComponent
{
    private static final List<String> MEDIUMS = List.of("ethernet", "wifi", "vpn", "virtual");

    @State private String selected = "";
    @State private String linkTo = "";
    @State private String error = "";
    @State private int tick = 0;

    private final DeviceRepository devices = new DeviceRepository();
    private final LinkRepository links = new LinkRepository();
    private final StatusEventRepository events = new StatusEventRepository();

    private static boolean allowed()
    {
        try { return Auth.user() != null; }
        catch (Exception e) { return false; }
    }

    private static long num(String s)
    {
        try { return Long.parseLong(s == null ? "" : s.trim()); }
        catch (NumberFormatException e) { return 0L; }
    }

    private Device device(String id)
    {
        long n = num(id);
        return n <= 0 ? null : DB.withConnection(() -> devices.findById(n));
    }

    // ───────────────────────── actions ─────────────────────────

    @Action
    public void refresh()
    {
        tick++;
        if (!allowed()) return;
        List<String> keys = new ArrayList<>();
        for (Device d : DB.withConnection(devices::findAll))
        {
            String k = Checks.keyOf(d);
            if (!k.isEmpty()) keys.add(k);
        }
        HostStatus.refresh(keys);
    }

    @Action
    public void select(String id)
    {
        if (!allowed() || device(id) == null) return;
        selected = String.valueOf(num(id));
        linkTo = "";
        error = "";
    }

    @Action
    public void clear()
    {
        selected = "";
        linkTo = "";
        error = "";
    }

    @Action
    public void pickLink(String id)
    {
        linkTo = String.valueOf(num(id)).equals(linkTo) ? "" : String.valueOf(num(id));
    }

    @Action
    public void addLink(String medium)
    {
        if (!allowed()) return;
        long a = num(selected), b = num(linkTo);
        if (a <= 0 || b <= 0 || a == b) { error = "Pick the device to link to"; return; }
        if (!MEDIUMS.contains(medium)) { error = "Unknown link type"; return; }
        if (device(selected) == null || device(linkTo) == null) { error = "Device not found"; return; }
        if (DB.withConnection(() -> links.between(a, b)) != null) { error = "These two devices are already linked"; linkTo = ""; return; }

        DB.withConnection(() -> links.create(a, b, medium, ""));
        linkTo = "";
        error = "";
    }

    @Action
    public void removeLink(String linkId)
    {
        if (!allowed()) return;
        long id = num(linkId);
        Link l = id <= 0 ? null : DB.withConnection(() -> links.findById(id));
        long sel = num(selected);
        if (l != null && (l.a() == sel || l.b() == sel)) DB.withConnection(() -> { l.delete(); return null; });
    }

    // ───────────────────────── view data ─────────────────────────

    public Map<String, Object> getTopo()
    {
        List<TopologyLayout.Dev> devs = new ArrayList<>();
        List<TopologyLayout.Lnk> lnks = new ArrayList<>();
        if (allowed())
        {
            for (Device d : DB.withConnection(devices::findAll))
            {
                devs.add(new TopologyLayout.Dev(d.id(), d.getName(), d.getKind(), d.getIp(), HostStatus.of(Checks.keyOf(d))));
            }
            for (Link l : DB.withConnection(links::findAll))
            {
                lnks.add(new TopologyLayout.Lnk(l.id(), l.a(), l.b(), l.getMedium(), l.getLabel()));
            }
        }
        return TopologyLayout.compute(devs, lnks, num(selected));
    }

    public boolean isHasSelected() { return allowed() && device(selected) != null; }
    public boolean isHasLinkTo() { return !linkTo.isEmpty(); }
    public String getError() { return error; }
    public String getEditUrl() { return "/devices/" + num(selected); }
    public int getDeviceCount() { return allowed() ? DB.withConnection(devices::findAll).size() : 0; }

    public List<Map<String, Object>> getMediums()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String m : MEDIUMS)
        {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("key", m);
            out.add(x);
        }
        return out;
    }

    /** Everything the panel shows about the selected device. */
    public Map<String, Object> getInfo()
    {
        Map<String, Object> m = new LinkedHashMap<>();
        Device d = allowed() ? device(selected) : null;
        m.put("name", d == null ? "" : d.getName());
        m.put("kind", d == null ? "" : DeviceKind.of(d.getKind()).label);
        m.put("badge", d == null ? "" : DeviceKind.of(d.getKind()).badge);
        m.put("ip", d == null ? "" : d.getIp());
        m.put("hasIp", d != null && !d.getIp().isEmpty());
        m.put("mac", d == null ? "" : d.getMac());
        m.put("hasMac", d != null && !d.getMac().isEmpty());
        m.put("note", d == null ? "" : d.getNote());
        m.put("hasNote", d != null && !d.getNote().isEmpty());
        m.put("public", d != null && d.isPublic());

        String key = d == null ? "" : Checks.keyOf(d);
        m.put("status", HostStatus.of(key));
        long ms = HostStatus.latency(key);
        m.put("latency", ms > 0 ? ms + " ms" : "");
        m.put("check", d == null ? "" : Checks.label(d));

        List<StatusEvent> evs = d == null ? List.of() : DB.withConnection(() -> events.forDevice(d.id()));
        long now = System.currentTimeMillis();
        Availability.Stats day = Availability.stats(evs, now, Availability.DAY);
        m.put("hasHistory", !evs.isEmpty());
        m.put("up24", Availability.percent(day.percent()));
        m.put("since", evs.isEmpty() ? "" : day.current().toUpperCase() + " " + Availability.duration(day.sinceMs()));
        m.put("sinceDown", "down".equals(day.current()));
        m.put("timeline", evs.isEmpty() ? List.of() : Availability.timeline(evs, now));
        return m;
    }

    public List<Map<String, Object>> getDeviceLinks()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        long sel = num(selected);
        if (!allowed() || sel <= 0) return out;
        for (Link l : DB.withConnection(links::findAll))
        {
            if (l.a() != sel && l.b() != sel) continue;
            Device other = DB.withConnection(() -> devices.findById(l.a() == sel ? l.b() : l.a()));
            if (other == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", String.valueOf(l.id()));
            m.put("other", other.getName());
            m.put("medium", l.getMedium());
            out.add(m);
        }
        return out;
    }

    public List<Map<String, Object>> getTargets()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        long sel = num(selected);
        if (!allowed() || sel <= 0) return out;
        List<Link> all = DB.withConnection(links::findAll);
        for (Device d : DB.withConnection(devices::findAll))
        {
            if (d.id() == sel) continue;
            boolean linked = false;
            for (Link l : all) if ((l.a() == sel && l.b() == d.id()) || (l.b() == sel && l.a() == d.id())) linked = true;
            if (linked) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", String.valueOf(d.id()));
            m.put("name", d.getName());
            m.put("picked", String.valueOf(d.id()).equals(linkTo));
            out.add(m);
        }
        return out;
    }

    @Override
    public String template() { return "components/topology-view.html"; }
}
