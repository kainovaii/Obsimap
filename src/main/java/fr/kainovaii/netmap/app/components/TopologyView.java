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
import java.util.regex.Pattern;

/**
 * The network map (server-rendered SVG) and its side panel: details of the selected device, add / edit form, links.
 * Everything is a LiveComponent action: no hand-written JavaScript. live:poll refreshes the status dots.
 */
@LiveComponentImpl
public class TopologyView extends LiveComponent
{
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.:_-]{0,251}");
    private static final Pattern MAC = Pattern.compile("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}");
    private static final List<String> MEDIUMS = List.of("ethernet", "wifi", "vpn", "virtual");

    @State private String selected = "";
    @State private String mode = "view";          // view | add | edit
    @State private String fName = "";
    @State private String fKind = "other";
    @State private String fIp = "";
    @State private String fMac = "";
    @State private String fNote = "";
    @State private String fMonitored = "1";
    @State private String fPublic = "0";
    @State private String linkTo = "";
    @State private String error = "";
    @State private int tick = 0;

    private final DeviceRepository devices = new DeviceRepository();
    private final LinkRepository links = new LinkRepository();
    private final StatusEventRepository events = new StatusEventRepository();

    // ───────────────────────── access ─────────────────────────

    /** Any logged-in user (the page itself is behind @RequireLogin). Tighten here if registration is open. */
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
        List<String> hosts = new ArrayList<>();
        for (Device d : DB.withConnection(() -> devices.findAll()))
        {
            if (d.isMonitored() && !d.getIp().isEmpty()) hosts.add(d.getIp());
        }
        HostStatus.refresh(hosts);
    }

    @Action
    public void select(String id)
    {
        if (!allowed() || device(id) == null) return;
        selected = String.valueOf(num(id));
        mode = "view";
        linkTo = "";
        error = "";
    }

    @Action
    public void clear()
    {
        selected = "";
        mode = "view";
        linkTo = "";
        error = "";
    }

    @Action
    public void startAdd()
    {
        if (!allowed()) return;
        selected = "";
        mode = "add";
        fName = "";
        fKind = "other";
        fIp = "";
        fMac = "";
        fNote = "";
        fMonitored = "1";
        fPublic = "0";
        error = "";
    }

    @Action
    public void startEdit()
    {
        Device d = allowed() ? device(selected) : null;
        if (d == null) return;
        mode = "edit";
        fName = d.getName();
        fKind = d.getKind();
        fIp = d.getIp();
        fMac = d.getMac();
        fNote = d.getNote();
        fMonitored = d.isMonitored() ? "1" : "0";
        fPublic = d.isPublic() ? "1" : "0";
        error = "";
    }

    @Action
    public void cancel()
    {
        mode = "view";
        error = "";
    }

    @Action
    public void setKind(String kind)
    {
        if (DeviceKind.valid(kind)) fKind = kind;
    }

    @Action
    public void toggleMonitored()
    {
        fMonitored = "1".equals(fMonitored) ? "0" : "1";
    }

    @Action
    public void togglePublic()
    {
        fPublic = "1".equals(fPublic) ? "0" : "1";
    }

    @Action
    public void save()
    {
        if (!allowed()) { error = "Not allowed"; return; }

        String name = fName == null ? "" : fName.trim();
        String ip = fIp == null ? "" : fIp.trim();
        String mac = fMac == null ? "" : fMac.trim().toLowerCase().replace('-', ':');
        String note = fNote == null ? "" : fNote.trim();

        if (name.isEmpty() || name.length() > 60) { error = "Name is required (60 characters max)"; return; }
        if (!DeviceKind.valid(fKind)) { error = "Pick a kind"; return; }
        if (!ip.isEmpty() && !HOST.matcher(ip).matches()) { error = "Invalid IP or host name"; return; }
        if (!mac.isEmpty() && !MAC.matcher(mac).matches()) { error = "Invalid MAC (aa:bb:cc:dd:ee:ff)"; return; }
        if (note.length() > 200) { error = "Note is too long (200 characters max)"; return; }
        boolean monitored = "1".equals(fMonitored);
        boolean pub = "1".equals(fPublic);

        if ("edit".equals(mode))
        {
            Device d = device(selected);
            if (d == null) { error = "Device not found"; return; }
            DB.withConnection(() -> { devices.update(d, name, fKind, ip, mac, note, monitored, pub); return null; });
        }
        else
        {
            Device d = DB.withConnection(() -> devices.create(name, fKind, ip, mac, note, monitored, pub));
            selected = String.valueOf(d.id());
        }
        mode = "view";
        error = "";
        refresh();
    }

    @Action
    public void remove()
    {
        Device d = allowed() ? device(selected) : null;
        if (d == null) return;
        DB.withConnection(() -> {
            links.removeAllOf(d.id());
            events.removeAllOf(d.id());
            d.delete();
            return null;
        });
        clear();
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

    /** Layout of the map (nodes, edges, size) for the SVG ("topo" in the template). */
    public Map<String, Object> getTopo()
    {
        List<TopologyLayout.Dev> devs = new ArrayList<>();
        List<TopologyLayout.Lnk> lnks = new ArrayList<>();
        if (allowed())
        {
            for (Device d : DB.withConnection(() -> devices.findAll()))
            {
                String status = d.isMonitored() && !d.getIp().isEmpty() ? HostStatus.of(d.getIp()) : "none";
                devs.add(new TopologyLayout.Dev(d.id(), d.getName(), d.getKind(), d.getIp(), status));
            }
            for (Link l : DB.withConnection(() -> links.findAll()))
            {
                lnks.add(new TopologyLayout.Lnk(l.id(), l.a(), l.b(), l.getMedium(), l.getLabel()));
            }
        }
        return TopologyLayout.compute(devs, lnks, num(selected));
    }

    public boolean isViewMode() { return "view".equals(mode); }
    public boolean isFormMode() { return !"view".equals(mode); }
    public boolean isEditing() { return "edit".equals(mode); }
    public boolean isHasSelected() { return allowed() && device(selected) != null; }
    public boolean isMonitoredOn() { return "1".equals(fMonitored); }
    public boolean isPublicOn() { return "1".equals(fPublic); }
    public boolean isHasLinkTo() { return !linkTo.isEmpty(); }

    public String getError() { return error; }
    public String getFName() { return fName; }
    public String getFIp() { return fIp; }
    public String getFMac() { return fMac; }
    public String getFNote() { return fNote; }

    /** Kind chips of the form. */
    public List<Map<String, Object>> getKinds()
    {
        List<Map<String, Object>> out = DeviceKind.options();
        for (Map<String, Object> k : out) k.put("active", k.get("key").equals(fKind));
        return out;
    }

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

    /** Details of the selected device. */
    public Map<String, Object> getInfo()
    {
        Map<String, Object> m = new LinkedHashMap<>();
        Device d = allowed() ? device(selected) : null;
        m.put("name", d == null ? "" : d.getName());
        m.put("kind", d == null ? "" : DeviceKind.of(d.getKind()).label);
        m.put("badge", d == null ? "" : DeviceKind.of(d.getKind()).badge);
        m.put("ip", d == null ? "" : d.getIp());
        m.put("mac", d == null ? "" : d.getMac());
        m.put("note", d == null ? "" : d.getNote());
        String status = d == null || !d.isMonitored() || d.getIp().isEmpty() ? "none" : HostStatus.of(d.getIp());
        m.put("status", status);
        long ms = d == null ? -1 : HostStatus.latency(d.getIp());
        m.put("latency", ms > 0 ? ms + " ms" : "");
        m.put("detail", d == null ? "" : HostStatus.detail(d.getIp()));

        // availability history
        List<StatusEvent> evs = d == null ? List.of() : DB.withConnection(() -> events.forDevice(d.id()));
        long now = System.currentTimeMillis();
        Availability.Stats day = Availability.stats(evs, now, Availability.DAY);
        Availability.Stats week = Availability.stats(evs, now, 7 * Availability.DAY);
        m.put("hasHistory", !evs.isEmpty());
        m.put("up24", Availability.percent(day.percent()));
        m.put("up7", Availability.percent(week.percent()));
        m.put("outages7", week.outages());
        m.put("down7", Availability.duration(week.downMs()));
        m.put("since", evs.isEmpty() ? "" : day.current().toUpperCase() + " for " + Availability.duration(day.sinceMs()));
        m.put("sinceDown", "down".equals(day.current()));
        m.put("timeline", evs.isEmpty() ? List.of() : Availability.timeline(evs, now));
        return m;
    }

    /** Links of the selected device: [{id, other, medium}]. */
    public List<Map<String, Object>> getDeviceLinks()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        long sel = num(selected);
        if (!allowed() || sel <= 0) return out;
        for (Link l : DB.withConnection(() -> links.findAll()))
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

    /** Devices the selected one can still be linked to: [{id, name, picked}]. */
    public List<Map<String, Object>> getTargets()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        long sel = num(selected);
        if (!allowed() || sel <= 0) return out;
        List<Link> all = DB.withConnection(() -> links.findAll());
        for (Device d : DB.withConnection(() -> devices.findAll()))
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

    public int getDeviceCount() { return allowed() ? DB.withConnection(() -> devices.findAll()).size() : 0; }

    @Override
    public String template() { return "components/topology-view.html"; }
}
