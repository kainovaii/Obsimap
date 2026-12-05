package fr.kainovaii.netmap.app.repository;

import com.obsidian.core.database.orm.model.Model;
import com.obsidian.core.database.orm.repository.BaseRepository;
import com.obsidian.core.di.annotations.Repository;
import fr.kainovaii.netmap.app.models.Device;

import java.util.ArrayList;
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

    public List<Device> findAllPublic()
    {
        List<Device> out = new ArrayList<>();
        for (Device d : findAll()) if (d.isPublic()) out.add(d);
        return out;
    }

    public Device create(String name, String kind, String ip, String mac, String note, boolean monitored, boolean pub)
    {
        return create(name, kind, ip, mac, note, monitored, pub, "", "ping", "", 0, 0);
    }

    public Device create(String name, String kind, String ip, String mac, String note, boolean monitored, boolean pub,
                         String group, String checkType, String checkTarget, int position, int groupPosition)
    {
        Device d = new Device();
        fill(d, name, kind, ip, mac, note, monitored, pub, group, checkType, checkTarget, position, groupPosition);
        d.saveIt();
        return d;
    }

    /** Writes only the sort orders, used by the up/down arrows of the device list. */
    public void setOrder(Device d, int position, int groupPosition)
    {
        d.set("position", position);
        d.set("group_position", groupPosition);
        d.saveIt();
    }

    public void update(Device d, String name, String kind, String ip, String mac, String note, boolean monitored, boolean pub)
    {
        update(d, name, kind, ip, mac, note, monitored, pub, d.getGroup(), d.getCheckType(), d.getCheckTarget(), d.getPosition(), d.getGroupPosition());
    }

    public void update(Device d, String name, String kind, String ip, String mac, String note, boolean monitored, boolean pub,
                       String group, String checkType, String checkTarget, int position, int groupPosition)
    {
        fill(d, name, kind, ip, mac, note, monitored, pub, group, checkType, checkTarget, position, groupPosition);
        d.saveIt();
    }

    private static void fill(Device d, String name, String kind, String ip, String mac, String note,
                             boolean monitored, boolean pub, String group, String checkType, String checkTarget,
                             int position, int groupPosition)
    {
        d.set("name", name);
        d.set("kind", kind);
        d.set("ip", ip == null ? "" : ip);
        d.set("mac", mac == null ? "" : mac);
        d.set("note", note == null ? "" : note);
        d.set("monitored", monitored ? 1 : 0);
        d.set("public", pub ? 1 : 0);
        d.set("group_name", group == null ? "" : group);
        d.set("check_type", checkType == null || checkType.isBlank() ? "ping" : checkType);
        d.set("check_target", checkTarget == null ? "" : checkTarget);
        d.set("position", position);
        d.set("group_position", groupPosition);
    }
}
