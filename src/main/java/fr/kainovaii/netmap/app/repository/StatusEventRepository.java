package fr.kainovaii.netmap.app.repository;

import com.obsidian.core.database.orm.model.Model;
import com.obsidian.core.database.orm.repository.BaseRepository;
import com.obsidian.core.di.annotations.Repository;
import fr.kainovaii.netmap.app.models.StatusEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Repository
public class StatusEventRepository extends BaseRepository<StatusEvent>
{
    public StatusEventRepository()
    {
        super(StatusEvent.class);
    }

    /** Every event, oldest first. */
    public List<StatusEvent> findAll()
    {
        List<StatusEvent> all = new ArrayList<>(Model.all(StatusEvent.class));
        all.sort(Comparator.comparingLong(StatusEvent::ts));
        return all;
    }

    /** Events of one device, oldest first. */
    public List<StatusEvent> forDevice(long deviceId)
    {
        List<StatusEvent> out = new ArrayList<>();
        for (StatusEvent e : findAll()) if (e.deviceId() == deviceId) out.add(e);
        return out;
    }

    public StatusEvent lastOf(long deviceId)
    {
        StatusEvent last = null;
        for (StatusEvent e : forDevice(deviceId)) last = e;
        return last;
    }

    public StatusEvent record(long deviceId, String status, long ts, String detail)
    {
        StatusEvent e = new StatusEvent();
        e.set("device_id", deviceId);
        e.set("status", status);
        e.set("ts", ts);
        e.set("detail", detail == null ? "" : detail);
        e.saveIt();
        return e;
    }

    public void removeAllOf(long deviceId)
    {
        for (StatusEvent e : findAll()) if (e.deviceId() == deviceId) e.delete();
    }

    /** Drops the events older than the retention, keeping the last one of each device (it defines its current state). */
    public void prune(long olderThan)
    {
        List<StatusEvent> all = findAll();
        java.util.Map<Long, StatusEvent> last = new java.util.HashMap<>();
        for (StatusEvent e : all) last.put(e.deviceId(), e);
        for (StatusEvent e : all)
        {
            if (e.ts() < olderThan && last.get(e.deviceId()) != e) e.delete();
        }
    }
}
