package fr.kainovaii.netmap.app.migrations;

import com.obsidian.core.database.Migration;

public class CreateDevicesTable extends Migration
{
    @Override
    public void up()
    {
        createTable("devices", table -> {
            table.id();
            table.string("name").notNull();
            table.string("kind").notNull();
            table.string("ip");
            table.string("mac");
            table.string("note");
            table.integer("monitored").notNull().defaultValue(1);
            table.integer("public").notNull().defaultValue(0);
            table.timestamps();
        });
    }

    @Override
    public void down()
    {
        dropTable("devices");
    }
}
