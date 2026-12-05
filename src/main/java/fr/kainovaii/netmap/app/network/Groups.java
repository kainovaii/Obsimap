package fr.kainovaii.netmap.app.network;

import fr.kainovaii.netmap.app.models.Device;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Two independent orders on the public status page: the order of the groups, and the order of the devices inside
 * a group. Every member of a group carries the same group_position, so a group moves as one block.
 *
 * Only public devices take part: the rest keep whatever they had and are listed apart.
 * After any change, normalize() renumbers everything to 10, 20, 30… so the two orders never drift.
 */
public final class Groups
{
    public static final int STEP = 10;

    private Groups() {}

    /** Public devices grouped and ordered: group label -> its devices, both in display order. */
    public static LinkedHashMap<String, List<Device>> ordered(List<Device> devices)
    {
        List<Device> pub = new ArrayList<>();
        for (Device d : devices) if (d.isPublic()) pub.add(d);

        pub.sort(Comparator.comparingInt(Device::getGroupPosition)
                .thenComparing(Device::getGroupLabel, String.CASE_INSENSITIVE_ORDER)
                .thenComparingInt(Device::getPosition)
                .thenComparing(Device::getName, String.CASE_INSENSITIVE_ORDER));

        LinkedHashMap<String, List<Device>> out = new LinkedHashMap<>();
        for (Device d : pub) out.computeIfAbsent(d.getGroupLabel(), k -> new ArrayList<>()).add(d);
        return out;
    }

    /** Devices that are not on the status page, by name. */
    public static List<Device> privateOnes(List<Device> devices)
    {
        List<Device> out = new ArrayList<>();
        for (Device d : devices) if (!d.isPublic()) out.add(d);
        out.sort(Comparator.comparing(Device::getName, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** Moves one device inside its own group. Returns the new order, or null when it cannot move. */
    public static LinkedHashMap<String, List<Device>> moveDevice(List<Device> devices, long id, boolean up)
    {
        LinkedHashMap<String, List<Device>> groups = ordered(devices);
        for (List<Device> members : groups.values())
        {
            int i = indexOf(members, id);
            if (i < 0) continue;
            int j = up ? i - 1 : i + 1;
            if (j < 0 || j >= members.size()) return null;      // already at the edge of its group
            Device moved = members.set(j, members.get(i));
            members.set(i, moved);
            return groups;
        }
        return null;
    }

    /** Moves a whole group. Returns the new order, or null when it cannot move. */
    public static LinkedHashMap<String, List<Device>> moveGroup(List<Device> devices, String label, boolean up)
    {
        LinkedHashMap<String, List<Device>> groups = ordered(devices);
        List<String> labels = new ArrayList<>(groups.keySet());
        int i = labels.indexOf(label);
        int j = up ? i - 1 : i + 1;
        if (i < 0 || j < 0 || j >= labels.size()) return null;

        String moved = labels.set(j, labels.get(i));
        labels.set(i, moved);

        LinkedHashMap<String, List<Device>> out = new LinkedHashMap<>();
        for (String l : labels) out.put(l, groups.get(l));
        return out;
    }

    /**
     * Writes 10, 20, 30… back onto the devices, both for the groups and inside each group.
     * Returns the devices whose numbers actually changed, so only those need saving.
     */
    public static List<Device> renumber(LinkedHashMap<String, List<Device>> groups)
    {
        List<Device> changed = new ArrayList<>();
        int g = 0;
        for (Map.Entry<String, List<Device>> e : groups.entrySet())
        {
            g += STEP;
            int p = 0;
            for (Device d : e.getValue())
            {
                p += STEP;
                if (d.getPosition() != p || d.getGroupPosition() != g)
                {
                    d.set("position", p);
                    d.set("group_position", g);
                    changed.add(d);
                }
            }
        }
        return changed;
    }

    /** The group_position a device joining this group should get, and the position putting it last in it. */
    public static int[] slotIn(List<Device> devices, String label)
    {
        LinkedHashMap<String, List<Device>> groups = ordered(devices);
        List<Device> members = groups.get(label == null || label.isEmpty() ? "Services" : label);
        if (members != null && !members.isEmpty())
        {
            int last = 0;
            for (Device d : members) last = Math.max(last, d.getPosition());
            return new int[]{last + STEP, members.get(0).getGroupPosition()};
        }
        int lastGroup = 0;
        for (List<Device> m : groups.values()) for (Device d : m) lastGroup = Math.max(lastGroup, d.getGroupPosition());
        return new int[]{STEP, lastGroup + STEP};       // brand new group, placed last
    }

    private static int indexOf(List<Device> list, long id)
    {
        for (int k = 0; k < list.size(); k++) if (list.get(k).id() == id) return k;
        return -1;
    }
}
