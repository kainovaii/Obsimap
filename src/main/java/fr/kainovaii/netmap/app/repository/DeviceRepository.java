package fr.kainovaii.netmap.app.repository;

import com.obsidian.core.database.orm.model.Model;
import com.obsidian.core.database.orm.repository.BaseRepository;
import com.obsidian.core.di.annotations.Repository;
import fr.kainovaii.netmap.app.models.Device;

import java.util.Comparator;
import java.util.List;

@Repository
public class DeviceRepository extends BaseRepository<Device>
{
    public DeviceRepository()
    {
        super(Device.class);
    }

    public Device findById(Object id)
    {
        return findBy("id", id);
    }

    public Device findByIp(String ip)
    {
        return ip == null || ip.isBlank() ? null : findBy("ip", ip);
    }

    public List<Device> findAll()
    {
        List<Device> all = Model.all(Device.class);
        all.sort(Comparator.comparing(Device::getName, String.CASE_INSENSITIVE_ORDER));
        return all;
    }

    public Device create(String name, String kind, String ip, String mac, String note, boolean monitored)
    {
        Device d = new Device();
        fill(d, name, kind, ip, mac, note, monitored);
        d.saveIt();
        return d;
    }

    public void update(Device d, String name, String kind, String ip, String mac, String note, boolean monitored)
    {
        fill(d, name, kind, ip, mac, note, monitored);
        d.saveIt();
    }

    private static void fill(Device d, String name, String kind, String ip, String mac, String note, boolean monitored)
    {
        d.set("name", name);
        d.set("kind", kind);
        d.set("ip", ip == null ? "" : ip);
        d.set("mac", mac == null ? "" : mac);
        d.set("note", note == null ? "" : note);
        d.set("monitored", monitored ? 1 : 0);
    }
}
