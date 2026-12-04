package fr.kainovaii.netmap.app.models;

import com.obsidian.core.database.orm.model.Model;
import com.obsidian.core.database.orm.model.Table;

/** A connection between two devices. */
@Table("links")
public class Link extends Model
{
    public long id() { return num("id"); }
    public long a() { return num("a_id"); }
    public long b() { return num("b_id"); }

    /** ethernet, wifi, vpn, virtual */
    public String getMedium() { String v = getString("medium"); return v == null ? "ethernet" : v; }

    public String getLabel() { String v = getString("label"); return v == null ? "" : v; }

    private long num(String col) { Object v = get(col); return v instanceof Number ? ((Number) v).longValue() : 0L; }
}
