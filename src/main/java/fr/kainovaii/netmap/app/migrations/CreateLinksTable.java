package fr.kainovaii.netmap.app.migrations;

import com.obsidian.core.database.Migration;

public class CreateLinksTable extends Migration
{
    @Override
    public void up()
    {
        createTable("links", table -> {
            table.id();
            table.integer("a_id").notNull();
            table.integer("b_id").notNull();
            table.string("medium").notNull();
            table.string("label");
            table.timestamps();
        });
    }

    @Override
    public void down()
    {
        dropTable("links");
    }
}
