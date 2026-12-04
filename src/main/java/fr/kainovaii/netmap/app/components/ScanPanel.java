package fr.kainovaii.netmap.app.components;

import com.obsidian.core.database.DB;
import com.obsidian.core.livecomponents.annotations.Action;
import com.obsidian.core.livecomponents.annotations.LiveComponentImpl;
import com.obsidian.core.livecomponents.annotations.State;
import com.obsidian.core.livecomponents.core.LiveComponent;
import com.obsidian.core.security.auth.Auth;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.network.NetworkScanner;
import fr.kainovaii.netmap.app.repository.DeviceRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Network discovery: scan a private network, then add the hosts found to the map. */
@LiveComponentImpl
public class ScanPanel extends LiveComponent
{
    @State private String cidr = "";
    @State private String error = "";
    @State private int tick = 0;

    private final DeviceRepository devices = new DeviceRepository();

    private static boolean allowed()
    {
        try { return Auth.user() != null; }
        catch (Exception e) { return false; }
    }

    @Action
    public void refresh() { tick++; }

    @Action
    public void scan()
    {
        if (!allowed()) { error = "Not allowed"; return; }
        String target = cidr == null || cidr.isBlank() ? NetworkScanner.defaultCidr() : cidr.trim();
        String err = NetworkScanner.start(target);
        error = err == null ? "" : err;
        if (err == null) cidr = target;
    }

    @Action
    public void add(String ip)
    {
        tick++;
        if (!allowed()) return;
        for (NetworkScanner.Found f : NetworkScanner.snapshot().found())
        {
            if (!f.ip().equals(ip)) continue;
            Device known = DB.withConnection(() -> devices.findByIp(ip));
            if (known != null) return;
            String name = f.host().isEmpty() ? f.ip() : f.host().split("\\.")[0];
            DB.withConnection(() -> devices.create(name, "other", f.ip(), f.mac(), "", true));
            return;
        }
    }

    @Action
    public void addAll()
    {
        tick++;
        if (!allowed()) return;
        for (NetworkScanner.Found f : NetworkScanner.snapshot().found()) add(f.ip());
    }

    public String getCidr() { return cidr == null || cidr.isEmpty() ? NetworkScanner.defaultCidr() : cidr; }
    public String getError() { return error; }

    public boolean isRunning() { return NetworkScanner.snapshot().running(); }
    public int getPercent() { return NetworkScanner.snapshot().percent(); }
    public boolean isHasResults() { return !NetworkScanner.snapshot().found().isEmpty(); }
    public String getScanError() { String e = NetworkScanner.snapshot().error(); return e == null ? "" : e; }
    public int getFoundCount() { return NetworkScanner.snapshot().found().size(); }

    /** Hosts found: [{ip, mac, host, known}]. */
    public List<Map<String, Object>> getFound()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!allowed()) return out;
        for (NetworkScanner.Found f : NetworkScanner.snapshot().found())
        {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ip", f.ip());
            m.put("mac", f.mac());
            m.put("host", f.host());
            m.put("known", DB.withConnection(() -> devices.findByIp(f.ip())) != null);
            out.add(m);
        }
        return out;
    }

    @Override
    public String template() { return "components/scan-panel.html"; }
}
