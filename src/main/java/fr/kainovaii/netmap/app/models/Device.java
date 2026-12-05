package fr.kainovaii.netmap.app.models;

import com.obsidian.core.database.orm.model.Model;
import com.obsidian.core.database.orm.model.Table;

/** A machine or piece of network gear on the map. */
@Table("devices")
public class Device extends Model
{
    public Object getId() { return getLong("id"); }

    public long id() { Object v = get("id"); return v instanceof Number ? ((Number) v).longValue() : 0L; }

    public String getName() { String v = getString("name"); return v == null ? "" : v; }

    /** internet, router, firewall, switch, ap, server, vm, container, pc, iot, other */
    public String getKind() { String v = getString("kind"); return v == null ? "other" : v; }

    public String getIp() { String v = getString("ip"); return v == null ? "" : v; }

    public String getMac() { String v = getString("mac"); return v == null ? "" : v; }

    public String getNote() { String v = getString("note"); return v == null ? "" : v; }

    public boolean isMonitored() { Integer v = getInteger("monitored"); return v == null || v != 0; }

    /** Shown on the public /status page. */
    public boolean isPublic() { Integer v = getInteger("public"); return v != null && v != 0; }

    /** ping (default), tcp or http. */
    public String getCheckType() { String v = getString("check_type"); return v == null || v.isBlank() ? "ping" : v; }

    /** Port for tcp (e.g. "443"), full URL for http ("https://x/y"), ignored for ping (uses the IP). */
    public String getCheckTarget() { String v = getString("check_target"); return v == null ? "" : v; }

    /** Free-form group name for the public status page ("Core", "Web"…). Empty = "Services". */
    public String getGroup() { String v = getString("group_name"); return v == null ? "" : v; }

    /** Sort order inside its group on the public status page: lower first, then by name. */
    public int getPosition() { Integer v = getInteger("position"); return v == null ? 0 : v; }

    /** Sort order of the whole group this device belongs to. Every member of a group shares this value. */
    public int getGroupPosition() { Integer v = getInteger("group_position"); return v == null ? 0 : v; }

    /** The group as shown: an empty group name means "Services". */
    public String getGroupLabel() { return getGroup().isEmpty() ? "Services" : getGroup(); }
}
