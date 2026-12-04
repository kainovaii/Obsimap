package fr.kainovaii.netmap.app.models;

import com.obsidian.core.database.orm.model.Model;
import com.obsidian.core.database.orm.model.Table;

/** A confirmed status change: the device went "up" or "down" at ts (epoch milliseconds). */
@Table("status_events")
public class StatusEvent extends Model
{
    public long id() { return num("id"); }
    public long deviceId() { return num("device_id"); }
    public long ts() { return num("ts"); }

    public String getStatus() { String v = getString("status"); return v == null ? "" : v; }
    public String getDetail() { String v = getString("detail"); return v == null ? "" : v; }

    private long num(String col) { Object v = get(col); return v instanceof Number ? ((Number) v).longValue() : 0L; }
}
