package org.airdial.radio;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.*;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RadioTest {
    private Context app;

    @Before
    public void setup() {
        app = RuntimeEnvironment.getApplication();
        Language.set(app, "system");
        app.getSharedPreferences("radio", 0).edit().clear().commit();
        new CatalogUpdates(app).prefs.edit().clear().putBoolean("auto", false).commit();
    }

    @Test
    public void automaticRefreshIsOptionalAndSameDigestSkipsPack() throws Exception {
        CatalogUpdates update = new CatalogUpdates(app);
        long now = System.currentTimeMillis();
        assertFalse(update.due(now));
        update.prefs.edit().putBoolean("auto",true).commit();
        assertTrue(update.due(now));
        String json = new org.json.JSONObject().put("revision", CatalogUpdates.BUNDLED_REVISION).put("schema", 3)
                .put("sha256", BuildConfig.CATALOG_SHA).put("bytes", 5732451)
                .put("stations",55448).put("streams",62047).toString();
        AtomicInteger requests = new AtomicInteger();
        CatalogUpdates.Fetch source = name -> {
            requests.incrementAndGet();
            assertEquals("manifest.json",name);
            return new ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        };
        assertFalse(update.check(source,source,false));
        assertFalse(update.check(source,source,false));
        assertEquals(1,requests.get());
        assertTrue(update.due(System.currentTimeMillis()+CatalogUpdates.DAY));
        assertFalse(update.check(source,source,true));
        assertEquals(2,requests.get());
    }

    @Test
    public void downloadIsAtomicAndPersistsAcrossReopen() throws Exception {
        CatalogUpdates update = new CatalogUpdates(app);
        byte[] packed;
        try (InputStream stream = app.getAssets().open("stations.pack")) {
            packed = stream.readAllBytes();
        }
        // Change the gzip timestamp only, simulating a new artifact with a valid database.
        packed[4] ^= 1;
        StringBuilder hex = new StringBuilder();
        for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(packed))
            hex.append(String.format(Locale.US,"%02x",b&255));
        org.json.JSONObject manifest = new org.json.JSONObject().put("revision",CatalogUpdates.BUNDLED_REVISION+100).put("schema",3)
                .put("sha256",hex.toString()).put("bytes",packed.length)
                .put("stations",55448).put("streams",62047);
        CatalogUpdates.Fetch source = name -> new ByteArrayInputStream(name.equals("manifest.json")
                ? manifest.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8) : packed);
        assertTrue(update.check(source,source,true));
        assertEquals(hex.toString(),new CatalogUpdates(app).digest());
        assertTrue(update.cached().isFile());
        try (Catalog reopened = new Catalog(app)) {
            reopened.open(app);
            assertEquals(55448,reopened.count);
        }
        manifest.put("revision",CatalogUpdates.BUNDLED_REVISION+99).put("sha256",BuildConfig.CATALOG_SHA);
        assertThrows(IOException.class, () -> update.check(source,source,true));
        manifest.put("revision",CatalogUpdates.BUNDLED_REVISION+101).put("sha256", "a".repeat(64));
        assertThrows(IOException.class, () -> update.check(source,source,true));
        assertThrows(IOException.class, () -> update.check(name -> {throw new IOException("offline");},name -> {throw new IOException("offline");},true));
        assertEquals(hex.toString(),update.digest());
        assertTrue(update.cached().isFile());
        manifest.put("bytes", 32*1024*1024);
        assertThrows(IOException.class, () -> update.check(source,source,true));
        assertEquals(hex.toString(),update.digest());
        update.cached().delete();
        try (Catalog recovery = new Catalog(app)) {
            recovery.open(app);
            assertEquals(BuildConfig.CATALOG_SHA,update.digest());
            assertEquals(55448,recovery.count);
        }
        if ("1".equals(System.getenv("AIRDIAL_LIVE_CATALOG"))) {
            // Opt-in public release check. Start from a different local digest to force the download.
            update.prefs.edit().putString("active","b".repeat(64)).commit();
            assertTrue(update.check(true));
            try (InputStream remote = CatalogUpdates.download("stations-" + update.digest() + ".pack")) {
                byte[] bytes = remote.readAllBytes();
                StringBuilder hash = new StringBuilder();
                for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(bytes))
                    hash.append(String.format(Locale.US,"%02x",b&255));
                assertEquals(update.digest(),hash.toString());
            }
        }
    }

    private byte[] offlineCatalog(long revision) throws Exception {
        byte[] pack;
        try (InputStream in = app.getAssets().open("stations.pack")) {
            pack = in.readAllBytes();
        }
        pack[4] ^= 1;
        StringBuilder hash = new StringBuilder();
        for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(pack))
            hash.append(String.format(Locale.US,"%02x",b & 255));
        String header = new org.json.JSONObject().put("schema",3).put("revision",revision)
                .put("stations",55448).put("streams",62047).put("sha256",hash.toString())
                .put("bytes",pack.length) + "\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(header.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        out.write(pack);
        return out.toByteArray();
    }

    @Test
    public void offlineUpdateRejectsDamageAndRollback() throws Exception {
        CatalogUpdates update = new CatalogUpdates(app);
        byte[] file = offlineCatalog(CatalogUpdates.BUNDLED_REVISION+10);
        assertTrue(update.importFile(new ByteArrayInputStream(file)));
        assertEquals("offline",update.prefs.getString("lastRoute",""));
        assertFalse(update.importFile(new ByteArrayInputStream(file)));
        String active = update.digest();
        file[file.length-1] ^= 1;
        assertThrows(IOException.class, () -> update.importFile(new ByteArrayInputStream(file)));
        byte[] older = offlineCatalog(CatalogUpdates.BUNDLED_REVISION+9);
        assertThrows(IOException.class, () -> update.importFile(new ByteArrayInputStream(older)));
        assertThrows(IOException.class, () -> update.importFile(new ByteArrayInputStream(new byte[20000])));
        assertEquals(active,update.digest());
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            assertEquals(55448,catalog.count);
        }
    }

    @Test
    public void automaticAndFixedUpdateRoutes() throws Exception {
        CatalogUpdates update = new CatalogUpdates(app);
        byte[] file = offlineCatalog(CatalogUpdates.BUNDLED_REVISION+10);
        int end = 0;
        while (file[end] != '\n') end++;
        final int cut = end+1;
        CatalogUpdates.Fetch manifest = name -> {
            assertEquals("manifest.json", name);
            return new ByteArrayInputStream(file,0,cut);
        };
        CatalogUpdates.Fetch blocked = name -> {throw new IOException("unreachable");};
        CatalogUpdates.Fetch unused = name -> {throw new AssertionError("unexpected channel");};
        assertTrue(update.check(blocked, name -> name.equals("manifest.json") ? manifest.open(name)
                : new ByteArrayInputStream(file,cut,file.length-cut),true));
        assertEquals("cdn",update.prefs.getString("lastRoute",""));
        update.prefs.edit().putString("route","github").apply();
        assertFalse(update.check(manifest,unused,true));
        assertThrows(IOException.class, () -> update.check(blocked,unused,true));
        update.prefs.edit().putString("route","cdn").apply();
        assertFalse(update.check(unused,manifest,true));
        assertThrows(IOException.class, () -> update.check(unused,blocked,true));
        update.reset();
        update.prefs.edit().putString("route","auto").apply();
        assertTrue(update.check(name -> name.equals("manifest.json") ? manifest.open(name)
                : new ByteArrayInputStream(new byte[6]), name -> {
            assertTrue(name.startsWith("stations-"));
            return new ByteArrayInputStream(file,cut,file.length-cut);
        },true));
        assertEquals("cdn",update.prefs.getString("lastRoute",""));
    }

    @Test
    public void snapshotSearchAndPaging() throws Exception {
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            assertTrue(catalog.count > 10000);
            assertTrue(catalog.regions.size() > 100);
            assertTrue(catalog.regions.get("CN") > 500);
            assertFalse(catalog.page("CN", "", "音乐", "", 0).isEmpty());
            assertFalse(catalog.page("", "", "", "英国 BBC", 0).isEmpty());
            assertTrue(catalog.page("", "", "", "x' or 1=1 --", 0).isEmpty());
            assertEquals(1, catalog.page("CN", "", "", "", -1).size());
            List<Station> first = catalog.page("", "", "", "", 0);
            List<Station> next = catalog.page("", "", "", "", Catalog.PAGE);
            assertEquals(Catalog.PAGE + 1, first.size());
            assertEquals(first.get(Catalog.PAGE).id(), next.get(0).id());
            assertEquals(next.get(0).id(), catalog.neighbor("", "", "", "",
                    first.get(Catalog.PAGE - 1), 1).id());
            Station last = catalog.neighbor("", "", "", "", first.get(0), -1);
            assertEquals(catalog.page("", "", "", "", catalog.count - 1).get(0).id(), last.id());
            assertEquals(first.get(0).id(), catalog.neighbor("", "", "", "", last, 1).id());
            List<Station> music = catalog.page("CN", "", "音乐", "", 0);
            assertEquals(music.get(0).id(), catalog.neighbor("CN", "", "音乐", "", music.get(1), -1).id());
            List<Station> bbc = catalog.page("", "", "", "英国 BBC", 0);
            assertEquals(bbc.get(0).id(), catalog.neighbor("", "", "", "英国 BBC", music.get(1), 1).id());
            assertNull(catalog.neighbor("", "", "", "not-a-real-station-987654321", last, 1));
        }
    }

    @Test
    public void mergedStationsKeepSearchAliasesAndRefreshFavorites() throws Exception {
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            List<Station> hits = catalog.page("CN", "", "", "北京交通广播", 0);
            assertEquals(1, hits.size());
            Station now = hits.get(0);
            assertTrue(now.sources.length() >= 2);
            assertEquals(now.id(), catalog.page("CN", "", "", "Beijing Traffic", 0).get(0).id());
            Station former = new Station("Beijing Traffic", "CN", "", "交通",
                    Station.custom("", "https://example.org/old").sources);
            Station personal = Station.custom("Beijing Traffic", "https://example.org/private");
            Library lib = new Library(app);
            lib.like(former);
            lib.like(now);
            lib.like(personal);
            lib.played(former);
            lib.refreshCatalog(catalog.replacements(lib.stars));
            Library saved = new Library(app);
            assertEquals(2, saved.stars.size());
            assertTrue(saved.liked(now));
            assertTrue(saved.liked(personal));
            assertEquals(now.id(), saved.recent.get(0).id());
            assertEquals(now.sources.length(), saved.recent.get(0).sources.length());
            assertEquals(1, catalog.page("CN", "", "", "海口交通广播", 0).size());
            assertEquals(1, catalog.page("CN", "", "", "海南交通广播", 0).size());
            assertNotEquals(catalog.page("CN", "", "", "海口交通广播", 0).get(0).id(),
                    catalog.page("CN", "", "", "海南交通广播", 0).get(0).id());
        }
    }

    @Test
    public void internationalAliasesKeepCountryAndCustomStationsSeparate() throws Exception {
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            String alias = "Jazz24 [AAC/64 kbit]";
            List<Station> hits = catalog.page("US", "", "", alias, 0);
            assertEquals(1, hits.size());
            Station now = hits.get(0);
            assertEquals("Jazz24", now.name);
            assertTrue(now.sources.length() >= 2);
            Set<String> links = new HashSet<>();
            for (int i = 0; i < now.sources.length(); i++) assertTrue(links.add(now.url(i)));
            Station former = new Station(alias, "US", "", "爵士",
                    Station.custom("", "https://example.org/old-jazz").sources);
            Station other = new Station(alias, "CA", "", "爵士",
                    Station.custom("", "https://example.org/other-jazz").sources);
            Station personal = Station.custom(alias, "https://example.org/custom-jazz");
            Library lib = new Library(app);
            for (Station station : Arrays.asList(former, other, personal, now)) {
                lib.like(station);
                lib.played(station);
            }
            lib.refreshCatalog(catalog.replacements(lib.stars));
            Library saved = new Library(app);
            assertEquals(3, saved.stars.size());
            assertEquals(3, saved.recent.size());
            assertTrue(saved.liked(now));
            assertTrue(saved.liked(other));
            assertTrue(saved.liked(personal));
            assertFalse(saved.liked(former));
            assertEquals(now.sources.length(), saved.recent.get(0).sources.length());
        }
    }

    @Test
    public void importedUrlsAndHls() throws Exception {
        String data =
                "\ufeff#EXTM3U\n"
                    + "#EXTINF:-1,晨间\n"
                    + "https://example.org/live.m3u8?t=123\n"
                    + "file:///etc/hosts\n"
                    + "http://example.org/a\n"
                    + "http://example.org/a\n"
                    + "ftp://radio.example\n";
        List<Station> a = Library.parse(new StringReader(data));
        assertEquals(2, a.size());
        assertEquals("HLS", a.get(0).format(0));
        assertEquals("晨间", a.get(0).name);
        assertNull(Station.custom("", "https://user:pw@example.org/r"));
        assertNull(Station.custom("", "content://radio/file"));
        assertThrows(
                IOException.class,
                () -> Library.parse(new StringReader("#EXTM3U\n#EXT-X-VERSION:3\n")));
    }

    @Test
    public void librarySurvivesRestartAndDeduplicates() {
        Library store = new Library(app);
        Station a = Station.custom("我的台", "https://example.org/a");
        store.like(a);
        store.played(a);
        store.played(a);
        store.add(Arrays.asList(a, a));
        Library copy = new Library(app);
        assertTrue(copy.liked(a));
        assertEquals(1, copy.recent.size());
        assertEquals(1, copy.added.size());
        copy.remove(a);
        Library deleted = new Library(app);
        assertFalse(deleted.liked(a));
        assertTrue(deleted.added.isEmpty());
        assertTrue(deleted.recent.isEmpty());
    }

    @Test
    public void removingCustomStationDoesNotEraseCatalogStationWithSameUrl() {
        Station personal = Station.custom("User label", "https://example.org/shared");
        Station listed = new Station("Public label", "GB", "", "音乐", personal.sources);
        Library lib = new Library(app);
        lib.add(Collections.singletonList(personal));
        lib.like(listed);
        lib.played(listed);
        lib.remove(personal);
        Library reopened = new Library(app);
        assertTrue(reopened.liked(listed));
        assertFalse(reopened.liked(personal));
        assertEquals(1, reopened.recent.size());
        assertTrue(reopened.added.isEmpty());
    }

    @Test
    public void oneMalformedFavoriteDoesNotHideLaterStations() throws Exception {
        Station station = Station.custom("Still saved", "https://example.org/still-saved");
        org.json.JSONArray rows = new org.json.JSONArray().put(new org.json.JSONArray())
                .put("invalid").put(station.json());
        app.getSharedPreferences("radio", 0).edit().putString("favorites", rows.toString()).apply();
        Library lib = new Library(app);
        assertEquals(1, lib.stars.size());
        assertTrue(lib.liked(station));
    }

    @Test
    public void changedPrimaryStreamKeepsStationIdentity() {
        Station old = new Station("Music", "FR", "", "音乐",
                Station.custom("", "https://example.org/old").sources);
        Station current = new Station("Music", "FR", "", "音乐",
                Station.custom("", "https://example.org/new").sources);
        Library lib = new Library(app);
        lib.like(old);
        lib.played(old);
        lib.refreshCatalog(Collections.singletonMap(old.catalogKey(), current));
        assertTrue(lib.liked(old));
        assertTrue(lib.liked(current));
        assertEquals(current.url(0), lib.stars.get(0).url(0));
        lib.played(current);
        assertEquals(1, lib.recent.size());
        lib.like(old);
        assertTrue(lib.stars.isEmpty());
    }

    @Test
    public void preferredStreamSurvivesRenameReorderAndClear() throws Exception {
        var a = Station.custom("A", "https://example.org/a").sources.get(0);
        var b = Station.custom("B", "https://example.org/b").sources.get(0);
        var c = Station.custom("C", "https://example.org/c").sources.get(0);
        Station old = new Station("FM", "GB", "", "", new org.json.JSONArray().put(a).put(b));
        Station updated = new Station("New FM", "GB", "", "", new org.json.JSONArray().put(c).put(a).put(b));
        Library lib = new Library(app);
        lib.played(old, 1);
        assertEquals(1, new Library(app).preferred(old));
        lib.refreshCatalog(Collections.singletonMap(old.catalogKey(), updated));
        Library reopened = new Library(app);
        assertEquals(2, reopened.preferred(updated));
        Station removed = new Station("New FM", "GB", "", "", new org.json.JSONArray().put(c).put(a));
        assertEquals(0, reopened.preferred(removed));
        reopened.clearRecent();
        assertEquals(0, reopened.preferred(updated));
        assertEquals(0, new Library(app).preferred(updated));
    }

    @Test
    public void pendingStreamFollowsUrlAcrossCatalogReorder() throws Exception {
        Station station = Station.custom("Test", "https://example.org/one");
        station.sources.put(Station.custom("Backup", "https://example.org/two").sources.get(0));
        String pending = station.url(1);
        assertEquals(1, station.lineFor(pending));
        station.sources.remove(0);
        assertEquals(0, station.lineFor(pending));
        assertEquals(0, station.lineFor("https://example.org/removed"));
    }

    @Test
    public void stalledStreamSwitchesAfterFiveSecondsAndHonorsManualSelection() throws Exception {
        // Accept TCP connections without responding, so no HTTP error can trigger an early retry.
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station s = Station.custom("测试电台", base + "/one.mp3");
            s.sources.put(Station.custom("备用", base + "/two.mp3").sources.get(0));
            RadioService service = Robolectric.setupService(RadioService.class);
            var clock = shadowOf(Looper.getMainLooper());
            try {
                service.tune(s, 0);
                clock.idleFor(Duration.ofMillis(4999));
                assertEquals(0, service.source);
                clock.idleFor(Duration.ofMillis(1));
                assertEquals(1, service.source);
                assertTrue(service.active());
                clock.idleFor(Duration.ofSeconds(5));
                assertEquals(R.string.failed, service.status());
                assertFalse(service.active());

                service.tune(s, 0);
                clock.idleFor(Duration.ofSeconds(4));
                service.tune(s, 1);
                clock.idleFor(Duration.ofMillis(4999));
                assertEquals(1, service.source);
                clock.idleFor(Duration.ofMillis(1));
                assertEquals(0, service.source);
                service.pause();
                clock.idleFor(Duration.ofSeconds(6));
                assertEquals(0, service.source);
                assertFalse(service.active());
                assertNull(service.error);
            } finally {
                service.onDestroy();
            }
        }
    }

    @Test
    public void updatedCatalogPreservesCurrentUrlAndReplacesRemovedStreams() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            var first = Station.custom("Old", base + "/a.mp3").sources.get(0);
            var second = Station.custom("Keep", base + "/b.mp3").sources.get(0);
            var third = Station.custom("New", base + "/c.mp3").sources.get(0);
            Station old = new Station("Old", "FR", "", "", new org.json.JSONArray().put(first).put(second));
            Station reordered = new Station("FM", "FR", "", "", new org.json.JSONArray().put(second).put(third));
            Station replaced = new Station("FM", "FR", "", "", new org.json.JSONArray().put(third));
            RadioService service = Robolectric.setupService(RadioService.class);
            var clock = shadowOf(Looper.getMainLooper());
            try {
                service.tune(old, 1);
                clock.idleFor(Duration.ofMillis(3000));
                service.refreshStation(reordered);
                assertSame(reordered, service.station);
                assertEquals(0, service.source);
                service.refreshStation(replaced);
                assertSame(reordered, service.station);
                assertSame(replaced, service.availableStation());
                clock.idleFor(Duration.ofMillis(2000));
                assertSame(replaced, service.station);
                assertTrue(service.active());
                assertEquals(replaced.url(0), service.onGetSession(null).getPlayer()
                        .getCurrentMediaItem().localConfiguration.uri.toString());
                service.tune(old, 1);
                service.refreshStation(replaced);
                service.pause();
                assertSame(replaced, service.station);
                assertEquals(0, service.source);
                assertFalse(service.active());
            } finally {
                service.onDestroy();
            }
        }
    }

    @Test
    public void mediaButtonCanRestartAfterAllRoutesTimeOut() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station s = Station.custom("Demo", base + "/one.mp3");
            s.sources.put(Station.custom("Backup", base + "/two.mp3").sources.get(0));
            RadioService service = Robolectric.setupService(RadioService.class);
            var clock = shadowOf(Looper.getMainLooper());
            try {
                service.tune(s, 0);
                clock.idleFor(Duration.ofSeconds(10));
                assertEquals(R.string.failed, service.status());
                var player = service.onGetSession(null).getPlayer();
                player.prepare();
                player.play();
                clock.idle();
                assertNull(service.error);
                assertFalse(service.failurePending);
                assertEquals(0, service.source);
                assertEquals(s.url(0), player.getCurrentMediaItem().localConfiguration.uri.toString());
                clock.idleFor(Duration.ofSeconds(5));
                assertEquals(1, service.source);
                assertTrue(service.active());
            } finally {
                service.onDestroy();
            }
        }
    }

    @Test
    public void failedStreamFallsBackAndCanBeStopped() throws Exception {
        ServerSocket server = new ServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0));
        AtomicInteger fallback = new AtomicInteger();
        Thread responder =
                new Thread(
                        () -> {
                            while (!server.isClosed()) {
                                try (Socket conn = server.accept()) {
                                    conn.setSoTimeout(2000);
                                    BufferedReader in =
                                            new BufferedReader(
                                                    new InputStreamReader(conn.getInputStream()));
                                    String line = in.readLine();
                                    if (line != null && line.contains("/two.mp3"))
                                        fallback.incrementAndGet();
                                    while (line != null && !line.isEmpty()) line = in.readLine();
                                    conn.getOutputStream()
                                            .write(
                                                    "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                                            .getBytes());
                                } catch (IOException ignored) {
                                }
                            }
                        });
        responder.setDaemon(true);
        responder.start();
        RadioService service = Robolectric.setupService(RadioService.class);
        try {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station s = Station.custom("测试", base + "/one.mp3");
            s.sources.put(Station.custom("备用", base + "/two.mp3").sources.get(0));
            service.tune(s, 0);
            for (int i = 0; i < 160 && service.error == null; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120));
                Thread.sleep(15);
            }
            assertTrue("fallback should request the second URL", fallback.get() > 0);
            assertNotNull(service.error);
            assertFalse(service.active());

            // Pause via a media control while a retry is queued, not via the app's own button.
            service.tune(s, 0);
            for (int i = 0; i < 160 && service.source == 0; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120));
                Thread.sleep(15);
            }
            assertEquals(R.string.switching, service.status());
            int requestsBeforePause = fallback.get();
            service.onGetSession(null).getPlayer().pause();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertFalse(service.active());
            assertEquals(requestsBeforePause, fallback.get());
            var controls = service.onGetSession(null).getPlayer();
            controls.prepare();
            controls.play();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(s.url(1), controls.getCurrentMediaItem().localConfiguration.uri.toString());
            assertTrue(service.active());

            service.tune(s, 0);
            service.pause();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertFalse(service.active());
            assertEquals(0, service.source);
            service.timer(1);
            assertTrue(service.deadline > 0);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61));
            assertEquals(0, service.deadline);
        } finally {
            service.onDestroy();
            server.close();
        }
    }

    private static View button(View view, String label) {
        if (label.contentEquals(Objects.toString(view.getContentDescription(), ""))) return view;
        if (view instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = button(g.getChildAt(i), label);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static void frame(View view, int w, int h) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, w, h);
    }

    private void capture(View root, String name, int w, int h) throws IOException {
        frame(root, w, h);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        File dir = new File("build/previews");
        dir.mkdirs();
        try (OutputStream os = new FileOutputStream(new File(dir, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, os));
        }
        bitmap.recycle();
    }

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h852dp-xxhdpi")
    public void englishSystemAndManualLanguage() throws Exception {
        assertEquals("system", Language.mode(app));
        assertEquals("WanderDial", Language.wrap(app).getString(R.string.app_name));
        assertEquals("Beijing", Language.display(Language.wrap(app), "北京"));
        try (Catalog db = new Catalog(app)) {
            db.open(app);
            assertFalse(db.page("", "", "", "Beijing traffic", 0).isEmpty());
        }
        try (ActivityController<MainActivity> activity =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View root = ((ViewGroup) activity.get().findViewById(android.R.id.content)).getChildAt(0);
            for (int i = 0; i < 160; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30));
                frame(root, 1179, 2556);
                if (button(root, "Add CNR-3 音乐之声 to favorites") != null) break;
                Thread.sleep(20);
            }
            assertNotNull(button(root, "Add CNR-3 音乐之声 to favorites"));
            capture(root, "home-en", 1179, 2556);
            button(root, "Add to favorites").performClick();
            button(root, "Add station").performClick();
            android.app.AlertDialog menu = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            org.robolectric.Shadows.shadowOf(menu).clickOnItem(4);
            android.app.AlertDialog languages = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(0, languages.getListView().getCheckedItemPosition());
            org.robolectric.Shadows.shadowOf(languages).clickOnItem(1);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("zh", Language.mode(app));
            assertEquals("世界之声", activity.get().getString(R.string.app_name));
            assertNotNull(button(activity.get().findViewById(android.R.id.content), "搜索电台"));
        }
        assertEquals(1, new Library(app).stars.size());
        try (ActivityController<MainActivity> reopened =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View root = reopened.get().findViewById(android.R.id.content);
            assertNotNull(button(root, "搜索电台"));
            assertEquals("世界之声", reopened.get().getString(R.string.app_name));
        }
        Language.set(app, "system");
        assertEquals("WanderDial", Language.wrap(app).getString(R.string.app_name));
    }

    @Test
    @Config(qualifiers = "fr-rFR-w393dp-h852dp-xxhdpi")
    public void nonChineseDefaultsToEnglish() {
        assertEquals("WanderDial", Language.wrap(app).getString(R.string.app_name));
        assertEquals("Search stations", Language.wrap(app).getString(R.string.search));
    }

    @Test
    public void regionLabelsAndSearchUseTheSameNames() throws Exception {
        Context chinese = Language.wrap(app);
        Language.set(app, "en");
        Context english = Language.wrap(app);
        String[][] names = {
            {"HK", "香港", "中国香港", "Hong Kong, China"},
            {"MO", "澳门", "中国澳门", "Macao, China"},
            {"TW", "台湾", "中国台湾", "Taiwan, China"}
        };
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            for (String[] row : names) {
                assertEquals(row[2], Language.country(chinese, row[0]));
                assertEquals(row[3], Language.country(english, row[0]));
                assertEquals(row[2], Language.area(chinese, row[1]));
                assertEquals(row[3], Language.area(english, row[1]));
                Station station = catalog.page(row[0], "", "", "", 0).get(0);
                assertEquals(row[2], Language.region(chinese, station));
                assertEquals(row[3], Language.region(english, station));
                for (String term : new String[]{row[1], row[2], row[3]}) {
                    assertTrue(station.matches(term));
                    assertFalse(catalog.page(row[0], "", "", term, 0).isEmpty());
                }
                if (catalog.provinces.containsKey(row[1])) {
                    Station local = catalog.page("CN", row[1], "", row[3], 0).get(0);
                    assertEquals(row[2], Language.region(chinese, local));
                    assertEquals(row[3], Language.region(english, local));
                    assertTrue(local.matches(row[2]));
                }
            }
            assertEquals("Beijing", Language.area(english, "北京"));
            assertEquals("China", Language.country(english, "CN"));
        }
    }

    @Test
    public void chineseSystemAndManualEnglish() {
        assertEquals("世界之声", Language.wrap(app).getString(R.string.app_name));
        Language.set(app, "en");
        assertEquals("WanderDial", Language.wrap(app).getString(R.string.app_name));
        assertEquals("News", Language.display(Language.wrap(app), "新闻"));
        Language.set(app, "system");
        assertEquals("新闻", Language.display(Language.wrap(app), "新闻"));
    }

    @Test
    public void homeAndFavoritesRender() throws Exception {
        RadioService service = Robolectric.setupService(RadioService.class);
        shadowOf(RuntimeEnvironment.getApplication())
                .setComponentNameAndServiceForBindService(
                        new ComponentName(app, RadioService.class),
                        service.onBind(new Intent(RadioService.LOCAL)));
        try (ActivityController<MainActivity> activity =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View root =
                    ((ViewGroup) activity.get().findViewById(android.R.id.content)).getChildAt(0);
            for (int i = 0; i < 150; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30));
                frame(root, 1179, 2556);
                if (button(root, "收藏电台") != null && button(root, "收藏CNR-3 音乐之声") != null) break;
                Thread.sleep(20);
            }
            capture(root, "home", 1179, 2556);
            assertNotNull(button(root, "播放源 1/1"));
            assertNotNull(button(root, "收藏CNR-3 音乐之声"));
            button(root, "收藏电台").performClick();
            assertEquals(1, new Library(app).stars.size());
            button(root, "收藏").performClick();
            capture(root, "favorites", 1179, 2556);
            button(root, "搜索电台").performClick();
            capture(root, "search", 1179, 1610);
            button(root, "退出搜索").performClick();
            button(root, "发现").performClick();
            Station demo = Station.custom("Demo FM", "http://127.0.0.1:1/one.mp3");
            demo.sources.put(Station.custom("Backup", "http://127.0.0.1:1/two.mp3").sources.get(0));
            service.tune(demo, 0);
            capture(root, "streams", 1179, 2556);
            button(root, "切换源 1/2").performClick();
            android.app.AlertDialog picker = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(2, picker.getListView().getCount());
            assertEquals(0, picker.getListView().getCheckedItemPosition());
            org.robolectric.Shadows.shadowOf(picker).clickOnItem(1);
            assertEquals(1, service.source);
            assertNotNull(button(root, "切换源 2/2"));
            service.pause();
            assertTrue("A cancelled connection must not be saved as a listen",
                    new Library(app).recent.isEmpty());
            button(root, "搜索电台").performClick();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            capture(root, "streams-compact", 960, 1610);
            View mini = org.robolectric.util.ReflectionHelpers.getField(activity.get(), "compactStreams");
            assertTrue(mini.isShown());
            assertEquals("切换源 2/2", mini.getTooltipText());
            mini.performClick();
            android.app.AlertDialog compactPicker = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(1, compactPicker.getListView().getCheckedItemPosition());
            compactPicker.dismiss();
            button(root, "退出搜索").performClick();
            button(root, "添加电台").performClick();
            assertTrue(
                    org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().isShowing());
        } finally {
            service.onDestroy();
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w640dp-h320dp-land-xhdpi")
    public void landscapeAndKeyboardLeaveRoomForStations() throws Exception {
        try (ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity a = activity.get();
            View root = ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
            ListView list = org.robolectric.util.ReflectionHelpers.getField(a, "list");
            for (int i = 0; i < 160 && list.getCount() == 0; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30));
                Thread.sleep(15);
            }
            assertTrue(list.getCount() > 0);
            capture(root, "landscape", 1280, 552);
            assertTrue(list.getHeight() >= 144);
            button(root, "Search stations").performClick();
            frame(root, 1280, 292);
            assertTrue(list.getHeight() >= 144);
            frame(root, 1280, 552);
            View bar = org.robolectric.util.ReflectionHelpers.getField(a, "compactBar");
            assertTrue(bar.isShown());
        }
    }

    private static Rect checkBrandLine(LinearLayout toolbar, String name, String info) {
        ArrayList<View> labels = new ArrayList<>();
        toolbar.findViewsWithText(labels, name, View.FIND_VIEWS_WITH_TEXT);
        assertEquals(info, 1, labels.size());
        TextView line = (TextView) labels.get(0);
        assertTrue(info, line.isShown());
        assertEquals(info, 1, line.getLineCount());
        assertEquals(info, 0, line.getLayout().getEllipsisCount(0));
        assertEquals(info, name.length(), line.getLayout().getLineEnd(0));
        assertTrue(info, line.getPaint().measureText(name) <= line.getWidth());
        assertTrue(info, line.getLayout().getHeight() <= line.getHeight());
        Rect bounds = new Rect();
        line.getDrawingRect(bounds);
        toolbar.offsetDescendantRectToMyCoords(line, bounds);
        assertTrue(info, bounds.top >= 0 && bounds.bottom <= toolbar.getHeight());
        return bounds;
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-560dpi")
    public void toolbarNameFitsAtPhoneWidthAndAfterResizing() throws Exception {
        float original = RuntimeEnvironment.getFontScale();
        try {
            for (float scale : new float[] {1f, 1.5f, 2f}) {
                RuntimeEnvironment.setFontScale(scale);
                for (String mode : new String[] {"zh", "en"}) {
                    Language.set(app, mode);
                    try (ActivityController<MainActivity> activity =
                            Robolectric.buildActivity(MainActivity.class).setup()) {
                        MainActivity a = activity.get();
                        LinearLayout toolbar = org.robolectric.util.ReflectionHelpers.getField(a, "toolbar");
                        float density = a.getResources().getDisplayMetrics().density;
                        toolbar.setBackgroundColor(Art.PAPER);
                        for (int width : new int[] {360, 320, 300, 411, 360}) {
                            int w = Math.round(width * density), h = Math.round(64 * density);
                            frame(toolbar, w, h);
                            if (width == 360 && scale == 1f)
                                capture(toolbar, "toolbar-" + mode, w, h);
                            String info = mode + " width=" + width + " fontScale=" + scale;
                            Rect english = checkBrandLine(toolbar, "WanderDial", info);
                            int search = button(toolbar, a.getString(R.string.search)).getLeft();
                            assertTrue(info, english.right <= search);
                            if (mode.equals("zh")) {
                                Rect chinese = checkBrandLine(toolbar, "世界之声", info);
                                assertTrue(info, chinese.right <= search);
                                assertEquals(info, chinese.left, english.left);
                                assertTrue(info, chinese.bottom <= english.top);
                            }
                            assertTrue(info, button(toolbar, a.getString(R.string.add_station)).getRight() <= w);
                        }
                    }
                }
            }
        } finally {
            RuntimeEnvironment.setFontScale(original);
            Language.set(app, "system");
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    public void narrowPlayerKeepsAllActionsOnScreen() throws Exception {
        try (ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity a = activity.get();
            View root = ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            frame(root, 640, 1200);
            View more = button(root, "Details and streams");
            View row = (View) more.getParent();
            assertTrue(more.isShown());
            assertTrue(more.getRight() <= row.getWidth());
            assertTrue(button(root, "Previous station").getLeft() >= 0);
        }
    }

    @Test
    public void failureDialogAppearsOnceAfterAllStreamsAndCanRetry() throws Exception {
        RadioService service = Robolectric.setupService(RadioService.class);
        shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(
                new ComponentName(app, RadioService.class), service.onBind(new Intent(RadioService.LOCAL)));
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"));
             ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            var clock = shadowOf(Looper.getMainLooper());
            clock.idleFor(Duration.ofMillis(100));
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station s = Station.custom("Jazz24", base + "/one.mp3");
            s.sources.put(Station.custom("备用", base + "/two.mp3").sources.get(0));
            service.tune(s, 0);
            clock.idleFor(Duration.ofMillis(9999));
            assertNull(org.robolectric.util.ReflectionHelpers.getField(activity.get(), "failureDialog"));
            clock.idleFor(Duration.ofMillis(1));
            android.app.Dialog failure = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertTrue(failure.isShowing());
            View card = ((ViewGroup) failure.findViewById(android.R.id.content)).getChildAt(0);
            capture(card, "streams-failed", 1071, 640);
            assertFalse(service.failurePending);
            button(card, "关闭").performClick();
            clock.idle();
            service.observer.run();
            assertFalse(failure.isShowing());
            assertNull(org.robolectric.util.ReflectionHelpers.getField(activity.get(), "failureDialog"));
            service.tune(s, 0);
            // Flush the first switch and its frame callbacks before the next deadline.
            clock.idleFor(Duration.ofMillis(5050));
            assertEquals(1, service.source);
            clock.idleFor(Duration.ofMillis(5050));
            assertNotNull(service.error);
            android.app.Dialog next = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertTrue(next.isShowing());
            assertNotSame(failure, next);
            ArrayList<View> retry = new ArrayList<>();
            next.getWindow().getDecorView().findViewsWithText(retry, "重新连接", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, retry.size());
            retry.get(0).performClick();
            assertTrue(service.active());
            assertEquals(0, service.source);
            assertNull(service.error);
            service.pause();
        } finally {
            service.onDestroy();
        }
    }
}
