package fr.kainovaii.netmap.app.migrations;

import com.obsidian.core.database.Migration;

/** One row per confirmed status change of a device (up / down): small, and enough to compute uptime. */
public class CreateStatusEventsTable extends Migration
{
    @Override
    public void up()
    {
        createTable("status_events", table -> {
            table.id();
            table.integer("device_id").notNull();
            table.string("status").notNull();
            table.integer("ts").notNull();
            table.string("detail");
            table.timestamps();
        });
    }

    @Override
    public void down()
    {
        dropTable("status_events");
    }
}
