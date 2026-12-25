package com.onwear.mini.dial;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.util.Log;
import android.util.LruCache;

import com.onwear.mini.data.Prefs;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The faces the app knows, each under a key: "file:NAME" for finished face files, "design:ID" for the user's own designs,
 * "starter:N" for the built-in designs, "built:ID" for the finished faces that come with the app (assets/faces).
 */
public final class FaceStore {

    public record Group(String name, List<String> keys) {
    }

    /** Pixels per point of the watch for saved pictures: sharp on a face's own page. */
    private static final float SCALE = 3.75f;

    /** Small pictures by key and age, so that a changed face gets a new one. */
    private static final LruCache<String, Bitmap> PICTURES =
            new LruCache<>((int) (Runtime.getRuntime().maxMemory() / 8)) {
                @Override
                protected int sizeOf(String key, Bitmap b) {
                    return b.getAllocationByteCount();
                }
            };
    /** By key and age, like the pictures. */
    private static final Map<String, String> NAMES = new ConcurrentHashMap<>();
    private static volatile List<Group> built;
    private static volatile List<String> starters;
    private static long version;

    private final Context context;

    public FaceStore(Context context) {
        this.context = context.getApplicationContext();
        if (version == 0) {
            try {
                version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
            } catch (PackageManager.NameNotFoundException e) {
                version = 1; // can't happen, it is this app
            }
            this.context.registerComponentCallbacks(new ComponentCallbacks2() {
                @Override
                public void onTrimMemory(int level) {
                    PICTURES.evictAll(); // the app may stay in the background for days to keep the watch connected
                }

                @Override
                public void onConfigurationChanged(Configuration c) {
                }

                @Override
                public void onLowMemory() {
                }
            });
        }
    }

    private File dir(String name) {
        File d = new File(context.getFilesDir(), name);
        d.mkdirs();
        return d;
    }

    public File files() {
        return dir("faces");
    }

    private File design(String key, String end) {
        return new File(dir("designs"), key.substring(7) + end);
    }

    public static boolean isFile(String key) {
        return key.startsWith("file:");
    }

    public static boolean isStarter(String key) {
        return key.startsWith("starter:");
    }

    public static boolean isBuilt(String key) {
        return key.startsWith("built:");
    }

    /** The user can change it, or a copy of it. */
    public static boolean isDesign(String key) {
        return !isFile(key) && !isBuilt(key);
    }

    /** It belongs to the user, who can delete it. */
    public static boolean isOwn(String key) {
        return !isStarter(key) && !isBuilt(key);
    }

    /** The user's designs, newest first, then the files by name. */
    public List<String> own() {
        List<String> out = new ArrayList<>();
        File[] designs = dir("designs").listFiles((d, n) -> n.endsWith(".json"));
        if (designs != null) {
            Arrays.sort(designs, (a, b) -> b.getName().compareTo(a.getName())); // the id is the time of creation
            for (File f : designs) {
                out.add("design:" + f.getName().replace(".json", ""));
            }
        }
        String[] files = files().list();
        if (files != null) {
            Arrays.sort(files, String.CASE_INSENSITIVE_ORDER);
            for (String f : files) {
                out.add("file:" + f);
            }
        }
        return out;
    }

    /** The finished faces that come with the app, see assets/faces/index.json. What is missing or broken is left out. */
    public List<Group> built() {
        if (built != null) {
            return built;
        }
        List<Group> out = new ArrayList<>();
        try (InputStream in = context.getAssets().open("faces/index.json")) {
            Set<String> there = Set.copyOf(Arrays.asList(context.getAssets().list("faces")));
            JSONArray groups = new JSONObject(new Scanner(in, "UTF-8").useDelimiter("\\A").next()).getJSONArray("groups");
            for (int i = 0; i < groups.length(); i++) {
                JSONObject g = groups.optJSONObject(i);
                JSONArray faces = g == null ? null : g.optJSONArray("faces");
                List<String> keys = new ArrayList<>();
                for (int k = 0; faces != null && k < faces.length(); k++) {
                    JSONObject f = faces.optJSONObject(k);
                    String id = f == null ? "" : f.optString("id");
                    if (there.contains(id + ".bin") && there.contains(id + ".webp")) {
                        keys.add("built:" + id);
                        NAMES.put(age("built:" + id), f.optString("name", id));
                    }
                }
                if (!keys.isEmpty()) {
                    out.add(new Group(g.optString("name", "More"), keys));
                }
            }
        } catch (Exception e) {
            Log.w("FaceStore", "no finished faces", e);
        }
        return built = out;
    }

    /** Leaves out a finished face that turned out to be broken. Main thread. */
    public void drop(String key) {
        built().forEach(g -> g.keys.remove(key));
        built.removeIf(g -> g.keys.isEmpty());
    }

    /** False if {@link #starters} would take a moment, which happens once after each update of the app. */
    public boolean startersReady() {
        return starters != null || Prefs.p(context).getLong("startersFor", 0) == version;
    }

    public List<String> starters() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < starterNames().size(); i++) {
            out.add("starter:" + i);
        }
        return out;
    }

    /** Making the designs only to know their names is slow, so the names are kept. */
    private List<String> starterNames() {
        if (starters == null) {
            SharedPreferences p = Prefs.p(context);
            if (!startersReady()) {
                List<String> names = new ArrayList<>();
                FaceDesign.starters(context).forEach(d -> names.add(d.name));
                p.edit().putString("starters", String.join("\n", names)).putLong("startersFor", version).apply();
            }
            starters = Arrays.asList(p.getString("starters", "").split("\n"));
        }
        return starters;
    }

    /** Null for finished faces, which can't be edited. */
    public FaceDesign load(String key) throws IOException {
        if (!isDesign(key)) {
            return null;
        }
        if (isStarter(key)) {
            return FaceDesign.starters(context).get(Integer.parseInt(key.substring(8)));
        }
        try {
            return FaceDesign.load(context, json(key), design(key, ".jpg"));
        } catch (JSONException e) {
            throw new IOException("This design can't be read", e);
        }
    }

    private String json(String key) throws IOException {
        return new String(Files.readAllBytes(design(key, ".json").toPath()), StandardCharsets.UTF_8);
    }

    public String name(String key) {
        if (isFile(key)) {
            return key.substring(5);
        }
        if (isBuilt(key)) {
            built(); // also reads the names
        }
        return NAMES.computeIfAbsent(age(key), k -> {
            try {
                return isBuilt(key) ? "Face" : isStarter(key) ? starterNames().get(Integer.parseInt(key.substring(8)))
                        : new JSONObject(json(key)).getString("name"); // without its photo
            } catch (IOException | JSONException | IndexOutOfBoundsException e) {
                return "Face";
            }
        });
    }

    public static String newKey() {
        return "design:" + System.currentTimeMillis();
    }

    public void save(String key, FaceDesign d) throws IOException {
        try {
            File part = design(key, ".part");
            Files.write(part.toPath(), d.toJson().toString().getBytes(StandardCharsets.UTF_8));
            if (!part.renameTo(design(key, ".json"))) {
                throw new IOException("Couldn't save the design");
            }
        } catch (JSONException e) {
            throw new IOException("Couldn't save the design", e);
        }
    }

    public void savePhoto(String key, Bitmap photo) throws IOException {
        try (OutputStream out = Files.newOutputStream(design(key, ".jpg").toPath())) {
            photo.compress(Bitmap.CompressFormat.JPEG, 95, out);
        }
    }

    public void delete(String key) {
        if (isFile(key)) {
            new File(files(), key.substring(5)).delete();
        } else if (isOwn(key)) {
            design(key, ".json").delete();
            design(key, ".jpg").delete();
        }
    }

    /** When the user's own face was last changed; 0 for the app's faces, and if it is gone. */
    private long changed(String key) {
        return !isOwn(key) ? 0 : (isFile(key) ? new File(files(), key.substring(5)) : design(key, ".json")).lastModified();
    }

    private String age(String key) {
        return key + "@" + changed(key);
    }

    // -------------------------------------------------------------- pictures

    /** The small picture if it is in memory, else null. */
    public Bitmap known(String key) {
        return PICTURES.get(age(key));
    }

    /** The small picture; stays in memory for a while. In the background. */
    public Bitmap thumb(String key, int width) throws IOException {
        String age = age(key);
        Bitmap b = PICTURES.get(age);
        if (b == null) {
            b = picture(key, width);
            PICTURES.put(age, b);
        }
        return b;
    }

    /** What the face looks like, not wider than this. In the background. */
    public Bitmap picture(String key, int width) throws IOException {
        ImageDecoder.Source source = isBuilt(key)
                ? ImageDecoder.createSource(context.getAssets(), "faces/" + key.substring(6) + ".webp")
                : ImageDecoder.createSource(drawn(key));
        return ImageDecoder.decodeBitmap(source, (d, info, src) -> {
            int w = info.getSize().getWidth();
            if (w > width) {
                d.setTargetSize(width, Math.round(info.getSize().getHeight() * width / (float) w));
            }
        });
    }

    /** The picture of a face that doesn't come with one: drawn once, then kept until the face or the app changes. */
    private File drawn(String key) throws IOException {
        File dir = new File(context.getCacheDir(), "faces");
        dir.mkdirs();
        String id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)) + "@"; // names can hold anything
        File out = new File(dir, id + changed(key) + "-" + version + ".webp");
        if (!out.exists()) {
            Bitmap b;
            if (isFile(key)) {
                FaceFile.Picture p = FaceFile.read(new File(files(), key.substring(5))).preview;
                b = Bitmap.createBitmap(p.pixels, p.width, p.height, Bitmap.Config.ARGB_8888);
            } else {
                b = load(key).draw(10, 9, 36, SCALE);
            }
            File part = File.createTempFile("part", null, dir);
            try (OutputStream o = Files.newOutputStream(part.toPath())) {
                b.compress(Bitmap.CompressFormat.WEBP_LOSSY, 95, o);
            }
            File[] old = dir.listFiles((d, n) -> n.startsWith(id) && !n.equals(out.getName()));
            for (File f : old == null ? new File[0] : old) {
                f.delete();
            }
            if (!part.renameTo(out)) {
                throw new IOException("Couldn't save the picture");
            }
        }
        return out;
    }

    // ----------------------------------------------------------------- watch

    /** The finished file for the watch. Slow. */
    public File file(String key) throws IOException {
        if (isFile(key)) {
            return new File(files(), key.substring(5));
        }
        File out = new File(context.getCacheDir(), "face.bin");
        if (isBuilt(key)) {
            try (InputStream in = context.getAssets().open("faces/" + key.substring(6) + ".bin")) {
                Files.copy(in, out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } else {
            Files.write(out.toPath(), load(key).build());
        }
        return out;
    }

    /** Remembers the face; only call it when the watch has all of it. */
    public void setOnWatch(String key) {
        Prefs.p(context).edit().putString("onWatch", age(key)).putString("onWatchMac", Prefs.mac(context))
                .putLong("onWatchAt", System.currentTimeMillis()).apply();
    }

    /** The face that was sent last. Null if there is none, it was changed or deleted since, or this is another watch. */
    public String onWatch() {
        String age = Prefs.p(context).getString("onWatch", null);
        String mac = Prefs.mac(context);
        if (age == null || mac == null || !mac.equals(Prefs.p(context).getString("onWatchMac", null))) {
            return null;
        }
        String key = age.substring(0, age.lastIndexOf('@'));
        boolean there = isOwn(key) || isStarter(key) && startersReady() && starters().contains(key)
                || built().stream().anyMatch(g -> g.keys.contains(key));
        return there && age.equals(age(key)) ? key : null;
    }

    public long onWatchSince() {
        return Prefs.p(context).getLong("onWatchAt", 0);
    }
}
