package dev.voxyquest.runtime;

import java.io.*;
import java.util.*;
import java.util.regex.*;

/**
 * What the mod Essential said about its connection, why a world did not open and whether there is
 * sound, for the session report. Only messages that are known to be about that, without names, account numbers, addresses and keys.
 */
final class ModReport {
    private ModReport(){}
    private static final int MOST=60;
    private static final Pattern WANTED=Pattern.compile(
        "OpenAL|[Ss]ound ?(?:[Ee]ngine started|System)|Terms Of Service to be accepted|Essential to be re-enabled|redirection rules for Mojang|hosts file|MC session token|Authenticating to Mojang"
        +"|rate-limit by Mojang|Session token appears|access token has expired|not allowed to join multiplayer|unexpected reply from Mojang"
        +"|Connection ?Manager|connection management|no longer supported|Failed to connect \\(|before re-(?:trying|connecting)|Essential does not support"
        +"|Failed to load (?:level data or )?datapacks|Registry loading errors|Failed to (?:load|parse) (?:registr|local/remote pack)|Couldn't (?:load|parse) (?:registr|tag|data file)"
        +"|QUIC|PseudoTCP|\\bICE\\b|STUN server|TURN server|No valid pairs|Using (?:Default|Legacy)Jre|Error occurred fetching https://[a-z.]*essential\\.gg");
    private static final Pattern START=Pattern.compile("^(\\[[^\\]]{1,40}\\]) \\[([^\\]]{1,80})/([A-Z]+)\\](?: \\[[^\\]]{0,80}\\])?: (.*)$");
    private static final Pattern CAUSE=Pattern.compile("^(?:Caused by: )?[a-z][\\w$]*(?:\\.[\\w$]+)+(?:Exception|Error)\\b.*");

    /** The list that follows "Registry loading errors". */
    private static final Pattern LIST=Pattern.compile("^>+ ?(?:Errors in|[a-z]).*");

    static String clean(String line){
        return line
            .replaceAll("(?i)\\b[0-9a-f]{8}-?(?:[0-9a-f]{4}-?){3}[0-9a-f]{12}\\b","<id>")
            .replaceAll("(Authenticating to Mojang as|agent for|agent at request from|session from|packet from|candidate from|in used by connection) [^ ]+","$1 <name>")
            .replaceAll("(?i)(starting connection between) .*? and .*?, we are","$1 <names>, we are")
            .replaceAll("(?i)(ufrag|pwd|token|password|authorization|secret)([\"']?\\s*[:=]\\s*)[^ ,)]+","$1$2<key>")
            .replaceAll("\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b","<address>")
            .replaceAll("(?i)(?<![\\w.])(?:[0-9a-f]{1,4}:){3,7}[0-9a-f:]*(?:%\\w+)?","<address>")
            .replaceAll("(?:/data/|\\bsaves/|\\./).*","<file>") // It may hold the name of a world.
            .replaceAll("[A-Za-z0-9_+/=-]{28,}","<long>");
    }
    /** Reads the end of the game's log. Returns nothing when all went well. */
    static List<String> read(BufferedReader log) throws IOException {
        ArrayDeque<String> found=new ArrayDeque<>();
        String line,last=null;
        int causes=0;
        while((line=log.readLine())!=null){
            Matcher start=START.matcher(line);
            boolean fresh=start.find();
            if(fresh){
                causes=0;
                String words=start.group(4);
                // What players write is nobody's business here.
                if(words.contains("[CHAT]") || words.startsWith("<") || start.group(2).startsWith("Server thread") || !WANTED.matcher(words).find()) continue;
                line=start.group(1)+" "+start.group(3)+": "+words;
                causes=6; // The reasons follow on lines of their own.
            }else if(causes==0 || !CAUSE.matcher(line).matches() && !LIST.matcher(line).matches()) continue;
            else{causes--;line="    "+line;}
            line=clean(line);
            if(line.length()>300) line=line.substring(0,300);
            // Without the time, the same message again and again says nothing new.
            String said=fresh?line.replaceFirst("^\\[[^\\]]*\\] ",""):line;
            if(said.equals(last)) continue;
            last=said;
            found.add(line);
            if(found.size()>MOST) found.remove();
        }
        return new ArrayList<>(found);
    }
}
