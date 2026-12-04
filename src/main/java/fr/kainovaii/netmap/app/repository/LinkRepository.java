package fr.kainovaii.netmap.app.repository;

import com.obsidian.core.database.orm.model.Model;
import com.obsidian.core.database.orm.repository.BaseRepository;
import com.obsidian.core.di.annotations.Repository;
import fr.kainovaii.netmap.app.models.Link;

import java.util.List;

@Repository
public class LinkRepository extends BaseRepository<Link>
{
    public LinkRepository()
    {
        super(Link.class);
    }

    public Link findById(Object id)
    {
        return findBy("id", id);
    }

    public List<Link> findAll()
    {
        return Model.all(Link.class);
    }

    /** The link between two devices, whatever the direction, or null. */
    public Link between(long a, long b)
    {
        for (Link l : findAll())
        {
            if ((l.a() == a && l.b() == b) || (l.a() == b && l.b() == a)) return l;
        }
        return null;
    }

    public Link create(long a, long b, String medium, String label)
    {
        Link l = new Link();
        l.set("a_id", a);
        l.set("b_id", b);
        l.set("medium", medium);
        l.set("label", label == null ? "" : label);
        l.saveIt();
        return l;
    }

    /** Removes every link touching this device (used when the device is deleted). */
    public void removeAllOf(long deviceId)
    {
        for (Link l : findAll())
        {
            if (l.a() == deviceId || l.b() == deviceId) l.delete();
        }
    }
}
