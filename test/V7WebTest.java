package com.teuji.mzou7agent;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * Desktop-JVM tests for v7 WebTools: Bing RSS / Wikipedia / Commons /
 * Openverse parsing from canned payloads, HTML-to-text extraction,
 * SHA-256, and download + page fetch against a local HTTP server
 * (size cap, type check, non-text rejection, 429 kind). No real
 * network is touched.
 *
 * Run:  javac -encoding UTF-8 -d /tmp/at \
 *         src/com/teuji/mzou7agent/Json.java \
 *         src/com/teuji/mzou7agent/WebTools.java \
 *         test/V7WebTest.java
 *       java -cp /tmp/at com.teuji.mzou7agent.V7WebTest
 */
public class V7WebTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) throws Exception {
        testBingRss();
        testWikipedia();
        testCommons();
        testOpenverse();
        testHtmlToText();
        testSha256();
        testLocalServer();
        System.out.println("---- " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    private static void testBingRss() {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\" ?>"
                + "<rss version=\"2.0\"><channel>"
                + "<title>Bing: عمّان</title>"
                + "<item><title>عمّان - ويكيبيديا</title>"
                + "<link>https://ar.wikipedia.org/wiki/%D8%B9%D9%85%D8%A7%D9%86</link>"
                + "<description>عمّان عاصمة الأردن &amp; أكبر مدنه</description>"
                + "<pubDate>Sat, 19 Dec 2026 20:53:00 GMT</pubDate></item>"
                + "<item><title><![CDATA[Android &amp; Accessibility]]></title>"
                + "<link>https://developer.android.com/guide/topics/ui/accessibility</link>"
                + "<description><![CDATA[Make apps accessible]]></description></item>"
                + "<item><title>no link item</title><link>notaurl</link></item>"
                + "</channel></rss>";
        List<WebTools.Result> r = WebTools.parseBingRss(xml);
        check("bing: 2 valid items (bad link dropped)", r.size() == 2);
        check("bing: arabic title kept", r.get(0).title.contains("عمّان"));
        check("bing: entity decoded in snippet",
                r.get(0).snippet.contains("الأردن & أكبر"));
        check("bing: CDATA unwrapped", r.get(1).title.contains("Android"));
        check("bing: source labelled", "Bing".equals(r.get(0).source));
        check("bing: empty xml -> empty", WebTools.parseBingRss("").isEmpty());
    }

    private static void testWikipedia() {
        String json = "{\"query\":{\"search\":["
                + "{\"title\":\"عمّان\",\"snippet\":\"<span class=\\\"searchmatch\\\">عمّان</span> عاصمة الأردن.\"},"
                + "{\"title\":\"البتراء\",\"snippet\":\"مدينة أثرية\"}]}}";
        List<WebTools.Result> r = WebTools.parseWikipediaSearch(json, "ar");
        check("wiki: 2 results", r.size() == 2);
        check("wiki: snippet tags stripped",
                r.get(0).snippet.equals("عمّان عاصمة الأردن."));
        check("wiki: url built on ar host",
                r.get(0).url.startsWith("https://ar.wikipedia.org/wiki/"));
        check("wiki: bad json -> empty",
                WebTools.parseWikipediaSearch("not json", "en").isEmpty());
    }

    private static void testCommons() {
        String json = "{\"query\":{\"pages\":{"
                + "\"123\":{\"title\":\"File:Amman citadel.jpg\",\"imageinfo\":[{"
                + "\"url\":\"https://upload.wikimedia.org/wikipedia/commons/e/e8/Amman_citadel.jpg?utm_source=commons\","
                + "\"thumburl\":\"https://thumb.wikimedia.org/thumb/Amman_citadel.jpg/500px-Amman_citadel.jpg?utm_source=x\","
                + "\"descriptionurl\":\"https://commons.wikimedia.org/wiki/File:Amman_citadel.jpg\","
                + "\"width\":3456,\"height\":4608,\"size\":2338462,"
                + "\"extmetadata\":{"
                + "\"LicenseShortName\":{\"value\":\"CC BY-SA 4.0\"},"
                + "\"LicenseUrl\":{\"value\":\"https://creativecommons.org/licenses/by-sa/4.0\"},"
                + "\"Artist\":{\"value\":\"<a href=\\\"//commons.wikimedia.org/wiki/User:X\\\">Khaled</a>\"}}}]}"
                + ",\"124\":{\"title\":\"File:Doc.pdf\",\"imageinfo\":[{"
                + "\"url\":\"https://upload.wikimedia.org/Doc.pdf\","
                + "\"width\":0,\"height\":0,\"size\":10,\"extmetadata\":{}}]}"
                + ",\"125\":{\"title\":\"File:Clip.webm\",\"imageinfo\":[{"
                + "\"url\":\"https://upload.wikimedia.org/Clip.webm\","
                + "\"width\":1280,\"height\":720,\"size\":999,"
                + "\"extmetadata\":{\"LicenseShortName\":{\"value\":\"CC0\"},"
                + "\"Credit\":{\"value\":\"Own work\"}}}]}"
                + "}}}";
        List<WebTools.Media> m = WebTools.parseCommons(json);
        check("commons: pdf dropped, image+video kept", m.size() == 2);
        WebTools.Media img = m.get(0).kind.equals("image") ? m.get(0) : m.get(1);
        check("commons: utm stripped from file url",
                img.fileUrl.endsWith("Amman_citadel.jpg"));
        check("commons: license parsed", "CC BY-SA 4.0".equals(img.license));
        check("commons: artist html stripped",
                "Khaled".equals(img.attribution));
        check("commons: dimensions parsed",
                img.width == 3456 && img.height == 4608);
        check("commons: size parsed", img.sizeBytes == 2338462L);
        check("commons: cirrus-busy error json -> empty",
                WebTools.parseCommons(
                        "{\"error\":{\"code\":\"cirrussearch-too-busy-error\"}}")
                        .isEmpty());
    }

    private static void testOpenverse() {
        String json = "{\"result_count\":1,\"results\":[{"
                + "\"title\":\"Cat\",\"url\":\"https://live.staticflickr.com/cat.jpg\","
                + "\"foreign_landing_url\":\"https://flickr.com/photos/x/1\","
                + "\"license\":\"by\",\"license_version\":\"2.0\","
                + "\"license_url\":\"https://creativecommons.org/licenses/by/2.0/\","
                + "\"creator\":\"Jane\",\"attribution\":\"\\\"Cat\\\" by Jane is licensed under CC BY 2.0\","
                + "\"width\":1024,\"height\":768,\"filesize\":12345}]}";
        List<WebTools.Media> m = WebTools.parseOpenverse(json);
        check("openverse: 1 result", m.size() == 1);
        check("openverse: license formatted",
                "CC BY 2.0".equals(m.get(0).license));
        check("openverse: attribution kept",
                m.get(0).attribution.contains("Jane"));
        check("openverse: kind image", "image".equals(m.get(0).kind));
    }

    private static void testHtmlToText() {
        String html = "<html><head><title>عنوان &amp; تجربة</title>"
                + "<style>body{color:red}</style></head><body>"
                + "<nav>قائمة تنقّل</nav>"
                + "<script>alert('x')</script>"
                + "<h1>مرحبا</h1><p>فقرة أولى&nbsp;هنا</p>"
                + "<ul><li>عنصر واحد</li><li>عنصر &#x627;ثنين</li></ul>"
                + "<footer>تذييل</footer></body></html>";
        check("html: title extracted + entity decoded",
                "عنوان & تجربة".equals(WebTools.htmlTitle(html)));
        String text = WebTools.htmlToText(html);
        check("html: script removed", !text.contains("alert"));
        check("html: style removed", !text.contains("color:red"));
        check("html: nav/footer removed",
                !text.contains("قائمة") && !text.contains("تذييل"));
        check("html: heading + paragraph kept",
                text.contains("مرحبا") && text.contains("فقرة أولى هنا"));
        check("html: numeric entity decoded", text.contains("عنصر اثنين"));
        check("html: list bullets", text.contains("• عنصر واحد"));
        check("arabic detection", WebTools.containsArabic("بحث عمّان")
                && !WebTools.containsArabic("search amman"));
    }

    private static void testSha256() {
        check("sha256 of \"abc\" matches known vector",
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
                        .equals(WebTools.sha256Hex(
                                "abc".getBytes(StandardCharsets.UTF_8))));
    }

    private static void testLocalServer() throws Exception {
        final byte[] payload = "hello-mzou7".getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/img.jpg", ex -> respond(ex, 200,
                "image/jpeg", payload));
        server.createContext("/big.jpg", ex -> respond(ex, 200,
                "image/jpeg", new byte[4096]));
        server.createContext("/page", ex -> respond(ex, 200,
                "text/html; charset=utf-8",
                ("<html><head><title>صفحة</title></head><body>"
                        + "<p>محتوى الصفحة</p><script>x()</script>"
                        + "</body></html>").getBytes(StandardCharsets.UTF_8)));
        server.createContext("/bin", ex -> respond(ex, 200,
                "application/octet-stream", payload));
        server.createContext("/limited", ex -> respond(ex, 429,
                "text/plain", "slow down".getBytes(StandardCharsets.UTF_8)));
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        if (!loopbackUsable(server.getAddress().getPort())) {
            // Some sandboxes reset Java loopback connections; the
            // download/fetch paths are then verified live instead.
            System.out.println("SKIP local-server section "
                    + "(Java loopback blocked in this environment)");
            server.stop(0);
            return;
        }
        File dir = Files.createTempDirectory("v7web").toFile();
        try {
            // Happy-path download: size + hash + type.
            File dest = new File(dir, "img.jpg");
            WebTools.Download d = WebTools.download(
                    base + "/img.jpg", dest.getPath(), 1024, "image/");
            check("download: size correct", d.sizeBytes == payload.length);
            check("download: sha256 correct",
                    d.sha256.equals(WebTools.sha256Hex(payload)));
            check("download: file written, no .part left",
                    dest.exists() && !new File(dest.getPath() + ".part").exists());
            check("download: content type reported",
                    d.contentType.contains("image/jpeg"));

            // Size cap: rejected, nothing left behind.
            File big = new File(dir, "big.jpg");
            String kind = kindOf(() -> WebTools.download(
                    base + "/big.jpg", big.getPath(), 1024, "image/"));
            check("download: too_large kind", "too_large".equals(kind));
            check("download: oversize leaves no file",
                    !big.exists() && !new File(big.getPath() + ".part").exists());

            // Type mismatch: image expected, octet-stream at /bin is
            // tolerated, but text/html page as image must fail.
            File wrong = new File(dir, "wrong.jpg");
            kind = kindOf(() -> WebTools.download(
                    base + "/page", wrong.getPath(), 100000, "image/"));
            check("download: bad_type kind", "bad_type".equals(kind));

            // Extension mismatch: video name for image expectation.
            File ext = new File(dir, "clip.mp4");
            kind = kindOf(() -> WebTools.download(
                    base + "/img.jpg", ext.getPath(), 1024, "image/"));
            check("download: extension mismatch bad_type",
                    "bad_type".equals(kind));

            // 429 surfaces as rate_limit, no retry.
            File limited = new File(dir, "limited.jpg");
            kind = kindOf(() -> WebTools.download(
                    base + "/limited", limited.getPath(), 1024, "image/"));
            check("download: 429 -> rate_limit", "rate_limit".equals(kind));

            // Bad URL scheme.
            kind = kindOf(() -> WebTools.download(
                    "ftp://example.com/x.jpg",
                    new File(dir, "x.jpg").getPath(), 1024, "image/"));
            check("download: bad_url kind", "bad_url".equals(kind));

            // Page fetch: title + text, script gone.
            WebTools.Page page = WebTools.fetchPage(base + "/page", 0);
            check("fetch: title", "صفحة".equals(page.title));
            check("fetch: text without script",
                    page.text.contains("محتوى الصفحة")
                            && !page.text.contains("x()"));

            // Non-text page rejected.
            kind = kindOf(() -> WebTools.fetchPage(base + "/bin", 0));
            check("fetch: binary -> bad_type", "bad_type".equals(kind));

            // Model formatting mentions urls.
            String block = WebTools.formatResultsForModel("عمّان",
                    WebTools.parseBingRss("<rss><channel><item>"
                            + "<title>T</title><link>https://example.com</link>"
                            + "<description>D</description></item>"
                            + "</channel></rss>"));
            check("format: numbered with url",
                    block.contains("1. T") && block.contains("example.com"));
        } finally {
            server.stop(0);
        }
    }

    /** True if a plain Java socket can talk HTTP to the local server. */
    private static boolean loopbackUsable(int port) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 2000);
            s.setSoTimeout(2000);
            s.getOutputStream().write(
                    "GET /img.jpg HTTP/1.0\r\n\r\n"
                            .getBytes(StandardCharsets.UTF_8));
            return s.getInputStream().read() == 'H';
        } catch (Exception e) {
            return false;
        }
    }

    private interface ThrowingCall {
        void run() throws Exception;
    }

    private static String kindOf(ThrowingCall call) {
        try {
            call.run();
            return "no-exception";
        } catch (WebTools.WebException e) {
            check("error message is arabic for kind " + e.kind,
                    WebTools.containsArabic(e.getMessage()));
            return e.kind;
        } catch (Exception e) {
            return "other:" + e;
        }
    }

    private static void respond(HttpExchange ex, int code, String type,
                                byte[] body) throws java.io.IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(code, body.length);
        OutputStream os = ex.getResponseBody();
        os.write(body);
        os.close();
    }
}
