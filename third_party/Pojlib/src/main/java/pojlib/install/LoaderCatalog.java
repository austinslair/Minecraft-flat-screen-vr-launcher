package pojlib.install;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;
import pojlib.util.GsonUtils;

/** Official catalog data only. Never use a user-supplied string as a download URL. */
public final class LoaderCatalog {
    private LoaderCatalog() {}
    private static final String NEO = "https://maven.neoforged.net/releases/net/neoforged/neoforge/";
    private static final String FABRIC = "https://meta.fabricmc.net/v2/versions/loader";
    private static final Map<String, String> cache = new HashMap<>();
    private static final Map<String, Long> timestamps = new HashMap<>();

    private static String read(String url) throws IOException {
        synchronized (cache) {
            if (cache.containsKey(url) && System.currentTimeMillis() - timestamps.get(url) < 3600000L)
                return cache.get(url);
        }
        HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(3500);
        connection.setReadTimeout(5000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent", "VoxyQuest/1.0 (Quest loader catalog)");
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Catalog unavailable");
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream data = new ByteArrayOutputStream()) {
                byte[] block = new byte[8192];
                int n;
                while ((n = in.read(block)) != -1) {
                    if (data.size() + n > 2_000_000) throw new IOException("Catalog too large");
                    data.write(block, 0, n);
                }
                String text = data.toString("UTF-8");
                synchronized (cache) {
                    cache.put(url, text);
                    timestamps.put(url, System.currentTimeMillis());
                }
                return text;
            }
        } finally { connection.disconnect(); }
    }

    static boolean matches(String mc, String build) {
        return mc != null && mc.matches("1\\.21\\.(1|4|5|8)") && build != null
                && build.matches("21\\." + mc.substring(5) + "\\.[0-9]{1,6}(-beta)?");
    }

    static int compare(String a, String b) {
        String[] x = a.replace("-beta", "").split("\\.");
        String[] y = b.replace("-beta", "").split("\\.");
        for (int i = 0; i < 3; i++) {
            int delta = Integer.compare(Integer.parseInt(x[i]), Integer.parseInt(y[i]));
            if (delta != 0) return delta;
        }
        return Boolean.compare(b.endsWith("-beta"), a.endsWith("-beta"));
    }

    public static List<String> builds(String loader, String mc) throws IOException {
        return builds(loader, mc, false);
    }

    private static List<String> builds(String loader, String mc, boolean automatic) throws IOException {
        List<String> result = new ArrayList<>();
        if ("neoforge".equals(loader)) {
            Matcher m = Pattern.compile("<version>([^<]+)</version>").matcher(read(NEO + "maven-metadata.xml"));
            while (m.find()) if (matches(mc, m.group(1))) result.add(m.group(1));
        } else if ("fabric".equals(loader)) {
            FabricMeta.FabricVersion[] versions = GsonUtils.GLOBAL_GSON.fromJson(read(FABRIC), FabricMeta.FabricVersion[].class);
            for (FabricMeta.FabricVersion v : versions)
                if ((!automatic || v.stable) && v.version.matches("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}") && compare(v.version, "0.14.0") >= 0) result.add(v.version);
        } else throw new IOException("Unknown loader");
        result.sort((a,b) -> compare(b,a));
        return result;
    }

    static String resolve(String loader, String mc, String preference) throws IOException {
        List<String> versions = builds(loader, mc, "auto".equals(preference));
        if ("auto".equals(preference)) {
            for (String build : versions) if (!build.endsWith("-beta")) return build;
            throw new IOException("No stable loader available");
        }
        if (!versions.contains(preference)) throw new IOException("Build unavailable for Minecraft " + mc);
        return preference;
    }
}
