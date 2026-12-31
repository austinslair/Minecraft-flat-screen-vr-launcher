package dev.voxyquest.vivecraft;

import net.minecraft.*;

/** Some mods open a message box of the desktop, from a program of their own. Here the game shows it. */
public final class Messages {
    private Messages(){}
    public static void show(String title,String text){
        var game=class_310.method_1551();
        game.execute(()->{
            var before=game.field_1755;
            game.method_1507(new class_403(()->game.method_1507(before),class_2561.method_43470(title),class_2561.method_43470(text)));
        });
    }
}
