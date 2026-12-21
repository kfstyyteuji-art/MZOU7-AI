package com.teuji.mzou7agent;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Real web access for MZOU/7 AI v7: keyless web search, readable page
 * fetch, licensed-media search, and a capped, hashed file download.
 * Pure Java (HttpURLConnection only, Java 8 source level) so it runs on
 * Android and on a desktop JVM for tests. No API keys anywhere.
 *
 * Sources, chosen because they were verified live from the build
 * environment on 2026-12-20 (Arabic + English queries):
 *   - Web search: Bing RSS (www.bing.com/search?format=rss) primary,
 *     Wikipedia search API (ar/en) as supplement/fallback.
 *     DuckDuckGo Lite/HTML was unreachable from the build network
 *     (connect timeout), so it is not used.
 *   - Licensed media: Wikimedia Commons API primary (keyword search,
 *     with an allimages prefix fallback when Commons search is busy),
 *     Openverse API secondary. Openverse answered HTTP 429 to the
 *     build network's shared IP; on the phone it may work, and a 429
 *     is surfaced honestly instead of retried. No Pinterest or other
 *     unlicensed sources.
 *
 * Politeness: an honest User-Agent naming the app, at most one request
 * per {@link #MIN_INTERVAL_MS} globally, and a 429 stops the call
 * immediately (no retry storm). Every request has connect/read
 * timeouts and a hard byte cap.
 *
 * IMPORTANT (download): {@link #download} must only be called by the
 * orchestrator after the user explicitly approved downloading that
 * file. Nothing in this class downloads on its own; search/fetch only
 * return metadata and text.
 *
 * All methods block on network I/O: call them off the UI thread.
 * Failures throw {@link WebException} with an Arabic, user-readable
 * message and a machine-readable {@code kind}.
 */
public final class WebTools {

    private WebTools() {
    }

    /** Honest identification; Wikimedia/Bing ask API clients for this. */
    public static final String USER_AGENT =
            "MZOU7-AI/7.0 (Android personal assistant; keyless web tools)";

    /** Minimum gap between any two HTTP requests from this class. */
    static final long MIN_INTERVAL_MS = 1000;

    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_SEARCH_BYTES = 512 * 1024;
    private static final int MAX_PAGE_BYTES = 1536 * 1024;
    public static final int DEFAULT_PAGE_CHARS = 12000;
    public static final long DEFAULT_DOWNLOAD_MAX_BYTES = 60L * 1024 * 1024;

    // ------------------------------------------------------------------
    // Types
    // ------------------------------------------------------------------

    /** Failure with a stable kind: network, timeout, rate_limit, http,
     *  too_large, bad_type, bad_url, parse, empty. Message is Arabic. */
    public static final class WebException extends Exception {
        public final String kind;
        public final int httpCode;

        WebException(String kind, String arabicMessage) {
            this(kind, arabicMessage, 0);
        }

        WebException(String kind, String arabicMessage, int httpCode) {
            super(arabicMessage);
            this.kind = kind;
            this.httpCode = httpCode;
        }
    }

    /** One web-search hit, ready to show or hand to the model. */
    public static final class Result {
        public final String title;
        public final String url;
        public final String snippet;
        /** "Bing" or "ويكيبيديا". */
        public final String source;

        Result(String title, String url, String snippet, String source) {
            this.title = title;
            this.url = url;
            this.snippet = snippet;
            this.source = source;
        }
    }

    /** A fetched page reduced to readable text. */
    public static final class Page {
        public final String title;
        public final String url;
        public final String text;
        public final String contentType;
        public final boolean truncated;

        Page(String title, String url, String text,
             String contentType, boolean truncated) {
            this.title = title;
            this.url = url;
            this.text = text;
            this.contentType = contentType;
            this.truncated = truncated;
        }
    }

    /** One licensed media file (image/video/audio) with attribution. */
    public static final class Media {
        public final String title;
        public final String fileUrl;
        public final String thumbUrl;
        public final String pageUrl;
        /** e.g. "CC BY-SA 4.0", "Public domain"; "" if the source omitted it. */
        public final String license;
        public final String licenseUrl;
        /** Author/attribution text (HTML stripped); may be "". */
        public final String attribution;
        public final int width;
        public final int height;
        public final long sizeBytes;
        /** "image", "video" or "audio". */
        public final String kind;
        /** "Wikimedia Commons" or "Openverse". */
        public final String source;

        Media(String title, String fileUrl, String thumbUrl, String pageUrl,
              String license, String licenseUrl, String attribution,
              int width, int height, long sizeBytes, String kind,
              String source) {
            this.title = title;
            this.fileUrl = fileUrl;
            this.thumbUrl = thumbUrl;
            this.pageUrl = pageUrl;
            this.license = license;
            this.licenseUrl = licenseUrl;
            this.attribution = attribution;
            this.width = width;
            this.height = height;
            this.sizeBytes = sizeBytes;
            this.kind = kind;
            this.source = source;
        }
    }

    /** Outcome of a verified download. */
    public static final class Download {
        public final String path;
        public final long sizeBytes;
        public final String sha256;
        public final String contentType;

        Download(String path, long sizeBytes, String sha256,
                 String contentType) {
            this.path = path;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
            this.contentType = contentType;
        }
    }

    // ------------------------------------------------------------------
    // Web search
    // ------------------------------------------------------------------

    /**
     * Searches the web without a key. English queries: Bing RSS first,
     * Wikipedia supplements thin results. Arabic queries: Arabic
     * Wikipedia first, because Bing RSS was verified live to return
     * irrelevant junk for Arabic queries (2026-12-20), with Bing as a
     * supplement. Either source failing still tries the other; if
     * everything fails the last error is thrown. Returns at most
     * {@code max} results, de-duplicated by URL.
     */
    public static List<Result> search(String query, int max)
            throws WebException {
        String q = cleanQuery(query);
        if (max < 1) max = 1;
        if (max > 20) max = 20;
        boolean arabic = containsArabic(q);
        List<Result> out = new ArrayList<Result>();
        WebException lastError = null;
        // First source.
        try {
            out.addAll(arabic
                    ? searchWikipedia(q, max, "ar")
                    : searchBing(q, max));
        } catch (WebException e) {
            lastError = e;
        }
        // Second source supplements only thin results. For Arabic,
        // enough Wikipedia hits mean no Bing junk is appended.
        if (shouldSupplement(out.size(), max)) {
            try {
                List<Result> more = arabic
                        ? searchBing(q, max)
                        : searchWikipedia(q, max, "en");
                Set<String> seen = new HashSet<String>();
                for (Result r : out) seen.add(r.url);
                for (Result r : more) {
                    if (seen.add(r.url)) out.add(r);
                }
            } catch (WebException e) {
                if (out.isEmpty()) lastError = e;
            }
        }
        if (out.isEmpty()) {
            if (lastError != null) throw lastError;
            throw new WebException("empty",
                    "ما لقيت نتائج عن «" + q + "». جرّب كلمات ثانية.");
        }
        if (out.size() > max) out = new ArrayList<Result>(out.subList(0, max));
        return out;
    }

    /** Supplement only when the first source is thin (<4 or <max). */
    static boolean shouldSupplement(int firstCount, int max) {
        return firstCount < Math.min(Math.max(max, 1), 4);
    }

    /** Bing RSS search (keyless). */
    public static List<Result> searchBing(String query, int max)
            throws WebException {
        // No count param: verified live it can switch Bing RSS to an
        // irrelevant result set; truncation happens client-side.
        String url = "https://www.bing.com/search?format=rss&q="
                + enc(cleanQuery(query));
        String xml = getText(url, MAX_SEARCH_BYTES,
                "application/rss+xml, text/xml, */*");
        List<Result> results = parseBingRss(xml);
        if (results.size() > max) {
            results = new ArrayList<Result>(results.subList(0, max));
        }
        return results;
    }

    /** Wikipedia full-text search; {@code lang} is "ar" or "en". */
    public static List<Result> searchWikipedia(String query, int max,
                                               String lang)
            throws WebException {
        String l = "ar".equals(lang) ? "ar" : "en";
        String url = "https://" + l + ".wikipedia.org/w/api.php"
                + "?action=query&list=search&format=json&srlimit="
                + Math.max(1, Math.min(max, 20))
                + "&srsearch=" + enc(cleanQuery(query));
        String json = getText(url, MAX_SEARCH_BYTES, "application/json");
        return parseWikipediaSearch(json, l);
    }

    /** Compact numbered block for handing results to the model. */
    public static String formatResultsForModel(String query,
                                               List<Result> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("نتائج بحث الويب عن «").append(query).append("»:\n");
        int i = 1;
        for (Result r : results) {
            sb.append(i++).append(". ").append(r.title)
                    .append(" (").append(r.source).append(")\n   ")
                    .append(r.url).append('\n');
            if (!r.snippet.isEmpty()) {
                sb.append("   ").append(r.snippet).append('\n');
            }
        }
        sb.append("استخدم هذه المصادر واذكر روابطها عند الحاجة، "
                + "ولا تخترع معلومات غير موجودة فيها.");
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Page fetch
    // ------------------------------------------------------------------

    /**
     * Fetches a page and extracts readable text (scripts/styles/tags
     * removed, entities decoded). Only textual content types are
     * accepted; binary downloads belong in {@link #download}.
     * {@code maxChars} caps the returned text (0 = default).
     */
    public static Page fetchPage(String url, int maxChars)
            throws WebException {
        if (maxChars <= 0) maxChars = DEFAULT_PAGE_CHARS;
        Response resp = get(url, MAX_PAGE_BYTES,
                "text/html, text/plain, application/xhtml+xml, */*;q=0.5");
        String type = resp.contentType == null ? "" : resp.contentType;
        String base = type.split(";")[0].trim().toLowerCase();
        if (!base.startsWith("text/") && !base.equals("application/xhtml+xml")
                && !base.equals("application/json")
                && !base.equals("application/xml")
                && !base.equals("application/rss+xml")
                && !base.isEmpty()) {
            throw new WebException("bad_type",
                    "هذا الرابط مش صفحة نصية (نوعه " + base
                            + ")، فما بقدر أقرأه كنص.");
        }
        String body = decode(resp.body, type);
        String title = "";
        String text;
        if (base.contains("html") || body.trim().startsWith("<")) {
            title = htmlTitle(body);
            text = htmlToText(body);
        } else {
            text = collapseBlankLines(body);
        }
        boolean truncated = text.length() > maxChars;
        if (truncated) text = text.substring(0, maxChars).trim();
        if (text.isEmpty()) {
            throw new WebException("empty",
                    "الصفحة فتحت بس ما فيها نص قابل للقراءة.");
        }
        return new Page(title, resp.finalUrl, text, type, truncated);
    }

    // ------------------------------------------------------------------
    // Licensed media
    // ------------------------------------------------------------------

    /**
     * Searches freely-licensed media (no key). Wikimedia Commons
     * keyword search first, its allimages prefix listing as fallback
     * when Commons search is busy/empty, then Openverse. Results carry
     * license + attribution so the app can credit correctly. Only
     * image/video/audio files are returned.
     */
    public static List<Media> searchMedia(String query, int max)
            throws WebException {
        String q = cleanQuery(query);
        if (max < 1) max = 1;
        if (max > 30) max = 30;
        WebException lastError = null;
        try {
            List<Media> commons = searchCommons(q, max);
            if (!commons.isEmpty()) return commons;
        } catch (WebException e) {
            lastError = e;
        }
        try {
            List<Media> openverse = searchOpenverse(q, max);
            if (!openverse.isEmpty()) return openverse;
        } catch (WebException e) {
            if (lastError == null || "rate_limit".equals(e.kind)) {
                lastError = e;
            }
        }
        if (lastError != null) throw lastError;
        throw new WebException("empty",
                "ما لقيت وسائط مرخّصة عن «" + q + "».");
    }

    /** Wikimedia Commons: keyword search, prefix fallback. */
    public static List<Media> searchCommons(String query, int max)
            throws WebException {
        String q = cleanQuery(query);
        int limit = Math.max(1, Math.min(max * 2, 50));
        String searchUrl = "https://commons.wikimedia.org/w/api.php"
                + "?action=query&generator=search&gsrnamespace=6&gsrlimit="
                + limit + "&gsrsearch=" + enc(q);
        List<Media> out = commonsQuery(searchUrl);
        if (out.isEmpty()) {
            // Commons' search backend sometimes answers "too busy";
            // the prefix listing still works and matches file titles.
            String prefix = q.split("\\s+")[0];
            String prefixUrl = "https://commons.wikimedia.org/w/api.php"
                    + "?action=query&generator=allimages&gailimit="
                    + limit + "&gaiprefix=" + enc(prefix);
            out = commonsQuery(prefixUrl);
        }
        sortMedia(out);
        if (out.size() > max) out = new ArrayList<Media>(out.subList(0, max));
        return out;
    }

    /**
     * One Commons API call. Requests a 480px thumbnail first; if that
     * yields nothing (verified live: a single TIFF in the result set
     * makes Commons reject the whole iiurlwidth request with
     * "urlparamnormal"), retries once without thumbnails.
     */
    private static List<Media> commonsQuery(String baseUrl)
            throws WebException {
        String common = "&prop=imageinfo&iiprop=url%7Csize%7Cextmetadata"
                + "&format=json";
        String json = getText(baseUrl + common + "&iiurlwidth=480",
                MAX_PAGE_BYTES, "application/json");
        List<Media> out = parseCommons(json);
        if (out.isEmpty()) {
            String json2 = getText(baseUrl + common,
                    MAX_PAGE_BYTES, "application/json");
            out = parseCommons(json2);
        }
        return out;
    }

    /** Openverse images (CC-licensed aggregator; anonymous, rate-limited). */
    public static List<Media> searchOpenverse(String query, int max)
            throws WebException {
        String url = "https://api.openverse.org/v1/images/?page_size="
                + Math.max(1, Math.min(max, 20))
                + "&license_type=all&filter_dead=false&q="
                + enc(cleanQuery(query));
        String json = getText(url, MAX_PAGE_BYTES, "application/json");
        List<Media> out = parseOpenverse(json);
        if (out.size() > max) out = new ArrayList<Media>(out.subList(0, max));
        return out;
    }

    // ------------------------------------------------------------------
    // Download (explicit, user-approved calls only)
    // ------------------------------------------------------------------

    /**
     * Downloads {@code url} to {@code destPath} with a hard size cap,
     * streaming SHA-256, and a sanity check: if {@code expectedTypePrefix}
     * is non-empty (e.g. "image/", "video/", "audio/") the response
     * Content-Type must start with it, and the destination extension
     * must be a known media/document extension for that family when one
     * is present. Writes to a ".part" sibling first and renames on
     * success, so a failed download never leaves a corrupt file at the
     * destination.
     *
     * The orchestrator must call this ONLY after the user explicitly
     * approved downloading this specific file; never automatically
     * after a search.
     */
    public static Download download(String url, String destPath,
                                    long maxBytes,
                                    String expectedTypePrefix)
            throws WebException {
        if (maxBytes <= 0) maxBytes = DEFAULT_DOWNLOAD_MAX_BYTES;
        checkHttpUrl(url);
        String block = downloadBlockReason(url, destPath, null);
        if (block != null) {
            throw new WebException("bad_type", block);
        }
        File dest = new File(destPath);
        File parent = dest.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new WebException("network",
                    "ما قدرت أنشئ مجلد التنزيل: " + parent.getPath());
        }
        File part = new File(destPath + ".part");
        HttpURLConnection conn = null;
        try {
            conn = openFollowingRedirects(url, "*/*");
            int code = conn.getResponseCode();
            if (code == 429) throw rateLimited();
            if (code < 200 || code >= 300) {
                throw new WebException("http",
                        "التنزيل فشل: الخادم ردّ برقم " + code + ".", code);
            }
            String type = conn.getContentType() == null
                    ? "" : conn.getContentType();
            String base = type.split(";")[0].trim().toLowerCase();
            String typeBlock = downloadBlockReason(url,
                    dest.getName(), base);
            if (typeBlock != null) {
                throw new WebException("bad_type", typeBlock);
            }
            // Actual type check even when the caller passed "": the
            // expected family is derived from the file name/URL.
            String expected = expectedTypePrefix == null
                    || expectedTypePrefix.isEmpty()
                    ? expectedTypePrefixFor(dest.getName(), url)
                    : expectedTypePrefix;
            if (!expected.isEmpty() && !base.isEmpty()
                    && !base.startsWith(expected.toLowerCase())
                    && !base.equals("application/octet-stream")) {
                throw new WebException("bad_type",
                        "نوع الملف (" + base + ") مش مثل المتوقع ("
                                + expected + ")، فأوقفت التنزيل.");
            }
            checkExtensionMatches(dest.getName(), expected);
            long declared = conn.getContentLengthLong();
            if (declared > maxBytes) {
                throw new WebException("too_large",
                        "حجم الملف (" + mb(declared) + " MB) أكبر من الحد ("
                                + mb(maxBytes) + " MB).");
            }
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long total = 0;
            InputStream in = wrapGzip(conn);
            FileOutputStream fos = new FileOutputStream(part);
            try {
                byte[] buf = new byte[16384];
                int n;
                boolean sniffed = false;
                while ((n = in.read(buf)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        fos.close();
                        part.delete();
                        throw new WebException("cancelled",
                                "أُلغي التنزيل بطلبك وحذفت الجزء المنزّل.");
                    }
                    if (!sniffed && n > 0) {
                        sniffed = true;
                        String magic = magicFamily(buf, n);
                        String want = expectedTypePrefix == null
                                || expectedTypePrefix.isEmpty()
                                ? expectedTypePrefixFor(
                                        dest.getName(), url)
                                : expectedTypePrefix;
                        if (magic != null && !want.isEmpty()
                                && !want.startsWith(magic)) {
                            fos.close();
                            part.delete();
                            throw new WebException("bad_type",
                                    "محتوى الملف الفعلي (" + magic
                                    + ") ما بناسب اسمه/نوعه المتوقع ("
                                    + want + ")، فأوقفت التنزيل.");
                        }
                    }
                    total += n;
                    if (total > maxBytes) {
                        fos.close();
                        part.delete();
                        throw new WebException("too_large",
                                "الملف تجاوز حد الحجم (" + mb(maxBytes)
                                        + " MB) أثناء التنزيل، فأوقفته وحذفت الجزء المنزّل.");
                    }
                    digest.update(buf, 0, n);
                    fos.write(buf, 0, n);
                }
            } finally {
                try { fos.close(); } catch (IOException ignored) { }
                try { in.close(); } catch (IOException ignored) { }
            }
            if (total == 0) {
                part.delete();
                throw new WebException("empty",
                        "التنزيل رجع ملف فاضي، فما حفظت شي.");
            }
            if (dest.exists() && !dest.delete()) {
                part.delete();
                throw new WebException("network",
                        "في ملف قديم بنفس الاسم وما قدرت أستبدله.");
            }
            if (!part.renameTo(dest)) {
                part.delete();
                throw new WebException("network",
                        "نزّلت الملف بس ما قدرت أنقله لمكانه النهائي.");
            }
            return new Download(dest.getPath(), total,
                    hex(digest.digest()), type);
        } catch (WebException e) {
            part.delete();
            throw e;
        } catch (SocketTimeoutException e) {
            part.delete();
            throw new WebException("timeout",
                    "التنزيل أخذ وقت طويل وانقطع. جرّب مرة ثانية.");
        } catch (Exception e) {
            // Includes RuntimeException from the HTTP stack (e.g. a
            // broken proxy response); never leak it raw to callers.
            part.delete();
            throw new WebException("network",
                    "فشل التنزيل: " + safeMsg(e));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ------------------------------------------------------------------
    // Parsers (package-private for JVM tests; no network)
    // ------------------------------------------------------------------

    private static final Pattern RSS_ITEM = Pattern.compile(
            "<item>(.*?)</item>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    static List<Result> parseBingRss(String xml) {
        List<Result> out = new ArrayList<Result>();
        if (xml == null) return out;
        Matcher m = RSS_ITEM.matcher(xml);
        while (m.find()) {
            String item = m.group(1);
            String title = decodeEntities(stripCdata(tagText(item, "title")));
            String link = decodeEntities(stripCdata(tagText(item, "link")));
            String desc = decodeEntities(stripCdata(
                    tagText(item, "description")));
            title = title.trim();
            link = link.trim();
            if (title.isEmpty() || !link.startsWith("http")) continue;
            out.add(new Result(title, link,
                    truncate(desc.trim(), 300), "Bing"));
        }
        return out;
    }

    static List<Result> parseWikipediaSearch(String json, String lang) {
        List<Result> out = new ArrayList<Result>();
        Object root = tryParseJson(json);
        Map<String, Object> query = asMap(asMap(root).get("query"));
        List<Object> search = asList(query.get("search"));
        for (Object o : search) {
            Map<String, Object> hit = asMap(o);
            String title = Json.str(hit, "title");
            if (title == null || title.trim().isEmpty()) continue;
            String snippet = htmlToText(Json.str(hit, "snippet"));
            String url = "https://" + lang + ".wikipedia.org/wiki/"
                    + enc(title.replace(' ', '_')).replace("+", "_");
            out.add(new Result(title.trim(), url,
                    truncate(snippet, 300), "ويكيبيديا"));
        }
        return out;
    }

    static List<Media> parseCommons(String json) {
        List<Media> out = new ArrayList<Media>();
        Object root = tryParseJson(json);
        Map<String, Object> pages = asMap(asMap(asMap(root).get("query"))
                .get("pages"));
        for (Object pageObj : pages.values()) {
            Map<String, Object> page = asMap(pageObj);
            List<Object> infos = asList(page.get("imageinfo"));
            if (infos.isEmpty()) continue;
            Map<String, Object> info = asMap(infos.get(0));
            String fileUrl = stripTracking(Json.str(info, "url"));
            if (fileUrl.isEmpty()) continue;
            String kind = mediaKind(fileUrl);
            if (kind == null) continue;
            Map<String, Object> meta = asMap(info.get("extmetadata"));
            String title = Json.str(page, "title");
            if (title.startsWith("File:")) title = title.substring(5);
            String artist = htmlToText(metaValue(meta, "Artist"));
            String credit = htmlToText(metaValue(meta, "Credit"));
            String attribution = !artist.isEmpty() ? artist : credit;
            out.add(new Media(
                    title.replace('_', ' ').trim(),
                    fileUrl,
                    stripTracking(Json.str(info, "thumburl")),
                    Json.str(info, "descriptionurl"),
                    metaValue(meta, "LicenseShortName"),
                    metaValue(meta, "LicenseUrl"),
                    truncate(attribution, 200),
                    (int) Json.num(info, "width", 0),
                    (int) Json.num(info, "height", 0),
                    (long) Json.num(info, "size", 0),
                    kind,
                    "Wikimedia Commons"));
        }
        return out;
    }

    static List<Media> parseOpenverse(String json) {
        List<Media> out = new ArrayList<Media>();
        Object root = tryParseJson(json);
        for (Object o : asList(asMap(root).get("results"))) {
            Map<String, Object> r = asMap(o);
            String fileUrl = Json.str(r, "url");
            if (fileUrl.isEmpty() || !fileUrl.startsWith("http")) continue;
            String license = Json.str(r, "license").toUpperCase();
            String version = Json.str(r, "license_version");
            if (!license.isEmpty() && !version.isEmpty()) {
                license = "CC " + license + " " + version;
            } else if (!license.isEmpty() && !"CC0".equals(license)
                    && !"PDM".equals(license)) {
                license = "CC " + license;
            }
            String attribution = Json.str(r, "attribution");
            if (attribution.isEmpty()) attribution = Json.str(r, "creator");
            String title = Json.str(r, "title");
            out.add(new Media(
                    title.isEmpty() ? "صورة مرخّصة" : title,
                    fileUrl,
                    Json.str(r, "thumbnail"),
                    Json.str(r, "foreign_landing_url"),
                    license,
                    Json.str(r, "license_url"),
                    truncate(attribution, 200),
                    (int) Json.num(r, "width", 0),
                    (int) Json.num(r, "height", 0),
                    (long) Json.num(r, "filesize", 0),
                    "image",
                    "Openverse"));
        }
        return out;
    }

    private static final Pattern TITLE_TAG = Pattern.compile(
            "<title[^>]*>(.*?)</title>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    static String htmlTitle(String html) {
        if (html == null) return "";
        Matcher m = TITLE_TAG.matcher(html);
        if (!m.find()) return "";
        return truncate(decodeEntities(stripTags(m.group(1))).trim(), 200);
    }

    /**
     * HTML -> readable plain text: drops script/style/head/nav/footer
     * chrome, turns block elements into line breaks, strips remaining
     * tags and decodes entities.
     */
    static String htmlToText(String html) {
        if (html == null || html.isEmpty()) return "";
        String s = html;
        s = s.replaceAll("(?is)<!--.*?-->", " ");
        s = s.replaceAll("(?is)<(script|style|noscript|svg|iframe|form|"
                + "nav|header|footer)[^>]*>.*?</\\1>", " ");
        s = s.replaceAll("(?is)<head[^>]*>.*?</head>", " ");
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</(p|div|li|tr|h[1-6]|section|article|"
                + "blockquote|pre|table|ul|ol)>", "\n");
        s = s.replaceAll("(?i)<li[^>]*>", "• ");
        s = stripTags(s);
        s = decodeEntities(s);
        return collapseBlankLines(s);
    }

    static String stripTags(String s) {
        return s == null ? "" : s.replaceAll("<[^>]*>", " ");
    }

    static String decodeEntities(String s) {
        if (s == null) return "";
        String out = s
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .replace("&rsquo;", "’")
                .replace("&lsquo;", "‘")
                .replace("&rdquo;", "”")
                .replace("&ldquo;", "“")
                .replace("&hellip;", "…")
                .replace("&mdash;", "—")
                .replace("&ndash;", "–");
        Matcher num = Pattern.compile("&#(x?[0-9a-fA-F]+);").matcher(out);
        StringBuffer sb = new StringBuffer();
        while (num.find()) {
            String code = num.group(1);
            int cp;
            try {
                cp = code.startsWith("x") || code.startsWith("X")
                        ? Integer.parseInt(code.substring(1), 16)
                        : Integer.parseInt(code);
            } catch (NumberFormatException e) {
                cp = ' ';
            }
            String rep = (cp > 0 && cp < 0x110000)
                    ? new String(Character.toChars(cp)) : " ";
            num.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        num.appendTail(sb);
        return sb.toString().replace("&amp;", "&");
    }

    static String sha256Hex(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------------------------
    // HTTP plumbing
    // ------------------------------------------------------------------

    private static final class Response {
        final byte[] body;
        final String contentType;
        final String finalUrl;

        Response(byte[] body, String contentType, String finalUrl) {
            this.body = body;
            this.contentType = contentType;
            this.finalUrl = finalUrl;
        }
    }

    private static String getText(String url, int maxBytes, String accept)
            throws WebException {
        Response r = get(url, maxBytes, accept);
        return decode(r.body, r.contentType);
    }

    private static Response get(String url, int maxBytes, String accept)
            throws WebException {
        checkHttpUrl(url);
        HttpURLConnection conn = null;
        try {
            conn = openFollowingRedirects(url, accept);
            int code = conn.getResponseCode();
            if (code == 429) throw rateLimited();
            if (code < 200 || code >= 300) {
                throw new WebException("http",
                        "المصدر ردّ برقم " + code
                                + "، فما قدرت أكمل الطلب.", code);
            }
            InputStream in = wrapGzip(conn);
            try {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new WebException("cancelled",
                                "أُلغي الطلب بطلبك.");
                    }
                    bos.write(buf, 0, n);
                    if (bos.size() > maxBytes) {
                        throw new WebException("too_large",
                                "الرد أكبر من الحد المسموح ("
                                        + (maxBytes / 1024) + " KB).");
                    }
                }
                return new Response(bos.toByteArray(),
                        conn.getContentType() == null
                                ? "" : conn.getContentType(),
                        conn.getURL().toString());
            } finally {
                try { in.close(); } catch (IOException ignored) { }
            }
        } catch (WebException e) {
            throw e;
        } catch (SocketTimeoutException e) {
            throw new WebException("timeout",
                    "الطلب أخذ وقت طويل وانقطع. تحقق من النت وجرّب ثانية.");
        } catch (IOException | RuntimeException e) {
            // RuntimeException covers HTTP-stack failures that are not
            // IOExceptions (malformed proxy/redirect responses).
            throw new WebException("network",
                    "ما قدرت أوصل للمصدر: " + safeMsg(e)
                            + ". تحقق من اتصال النت.");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Opens a GET connection, following redirects manually so
     * http->https hops work too. Enforces the global rate limit.
     */
    private static HttpURLConnection openFollowingRedirects(String url,
                                                            String accept)
            throws IOException, WebException {
        String current = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            throttle();
            HttpURLConnection conn =
                    (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", accept);
            conn.setRequestProperty("Accept-Encoding", "gzip");
            conn.setRequestProperty("Accept-Language", "ar,en;q=0.8");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303
                    || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new WebException("http",
                            "المصدر حوّلني لمكان فاضي.", code);
                }
                current = new URL(new URL(current), loc).toString();
                checkHttpUrl(current);
                continue;
            }
            return conn;
        }
        throw new WebException("http", "روابط تحويل كثيرة، فأوقفت الطلب.");
    }

    private static long lastRequestAt = 0;

    /** Global politeness gate: one request per MIN_INTERVAL_MS. */
    private static synchronized void throttle() {
        long now = System.currentTimeMillis();
        long wait = lastRequestAt + MIN_INTERVAL_MS - now;
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        lastRequestAt = System.currentTimeMillis();
    }

    private static InputStream wrapGzip(HttpURLConnection conn)
            throws IOException {
        InputStream in = conn.getInputStream();
        String enc = conn.getContentEncoding();
        if (enc != null && enc.toLowerCase().contains("gzip")) {
            return new GZIPInputStream(in);
        }
        return in;
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    private static WebException rateLimited() {
        return new WebException("rate_limit",
                "المصدر طلب نهدّي الطلبات (429). استنى شوي وجرّب ثانية.", 429);
    }

    /**
     * https only, public hosts only. Private/local/loopback/link-
     * local addresses are refused in fetch and download alike,
     * including redirect hops and names resolving to them.
     */
    private static void checkHttpUrl(String url) throws WebException {
        String reason = urlBlockReason(url);
        if (reason != null) throw new WebException("bad_url", reason);
        String host = hostOf(url);
        if (host != null && !isIpLiteral(host)) {
            try {
                java.net.InetAddress[] addrs =
                        java.net.InetAddress.getAllByName(host);
                for (java.net.InetAddress a : addrs) {
                    if (a.isLoopbackAddress() || a.isSiteLocalAddress()
                            || a.isLinkLocalAddress()
                            || a.isAnyLocalAddress()
                            || a.isMulticastAddress()) {
                        throw new WebException("bad_url",
                                "الرابط بيحلّ لعنوان خاص/محلي ("
                                + host + ")، فرفضته.");
                    }
                }
            } catch (java.net.UnknownHostException e) {
                // Let the connection itself report the DNS failure.
            }
        }
    }

    /** Pure: why this URL is refused, or null when it is allowed. */
    static String urlBlockReason(String url) {
        if (url == null || url.trim().isEmpty()) {
            return "الرابط فاضي.";
        }
        String u = url.trim();
        String lower = u.toLowerCase(java.util.Locale.US);
        if (lower.startsWith("http://")) {
            return "رابط http غير مشفّر مرفوض؛ لازم https: " + u;
        }
        if (!lower.startsWith("https://")) {
            return "الرابط مش صالح: لازم يبدأ بـ https.";
        }
        String host = hostOf(u);
        if (host == null || host.isEmpty()) {
            return "الرابط بلا نطاق صالح: " + u;
        }
        if (isPrivateOrLocalHost(host)) {
            return "عنوان خاص/محلي مرفوض (" + host
                    + ")؛ ما بجيب ولا بنزّل من الشبكة المحلية.";
        }
        return null;
    }

    static boolean isPublicHttpsUrl(String url) {
        return urlBlockReason(url) == null;
    }

    /** Host part of a URL (no port/userinfo), lower-case, or null. */
    static String hostOf(String url) {
        if (url == null) return null;
        try {
            String host = new URL(url.trim()).getHost();
            return host == null ? null
                    : host.toLowerCase(java.util.Locale.US);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isIpLiteral(String host) {
        return parseIpv4(host) != null || host.contains(":")
                || parseNumericIp(host) != null;
    }

    /** Pure private/local/loopback/link-local host check. */
    static boolean isPrivateOrLocalHost(String host) {
        if (host == null) return true;
        String h = host.trim().toLowerCase(java.util.Locale.US);
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length() - 1);
        }
        if (h.equals("localhost") || h.endsWith(".localhost")
                || h.endsWith(".local") || h.endsWith(".internal")
                || h.endsWith(".lan") || h.endsWith(".home")) {
            return true;
        }
        if (h.equals("::1") || h.equals("::")
                || h.startsWith("fe8") || h.startsWith("fe9")
                || h.startsWith("fea") || h.startsWith("feb")
                || h.startsWith("fc") && h.contains(":")
                || h.startsWith("fd") && h.contains(":")
                || h.startsWith("::ffff:")) {
            if (h.startsWith("::ffff:")) {
                return isPrivateOrLocalHost(h.substring(7));
            }
            return true;
        }
        long[] ip = parseIpv4(h);
        if (ip == null) ip = parseNumericIp(h);
        if (ip != null) {
            long a = ip[0], b = ip[1];
            return a == 0 || a == 10 || a == 127
                    || (a == 172 && b >= 16 && b <= 31)
                    || (a == 192 && b == 168)
                    || (a == 169 && b == 254)
                    || (a == 100 && b >= 64 && b <= 127)
                    || a >= 224;
        }
        return false;
    }

    private static long[] parseIpv4(String h) {
        String[] parts = h.split("\\.");
        if (parts.length != 4) return null;
        long[] out = new long[4];
        for (int i = 0; i < 4; i++) {
            Long v = parseIpPart(parts[i]);
            if (v == null || v > 255) return null;
            out[i] = v;
        }
        return out;
    }

    /** Single-number IP forms: 2130706433, 0x7f000001, 017700000001. */
    private static long[] parseNumericIp(String h) {
        Long v = parseIpPart(h);
        if (v == null || v > 0xFFFFFFFFL) return null;
        // A plain small number is not a host we accept as public.
        return new long[]{(v >> 24) & 255, (v >> 16) & 255,
                (v >> 8) & 255, v & 255};
    }

    private static Long parseIpPart(String part) {
        if (part == null || part.isEmpty()) return null;
        try {
            if (part.startsWith("0x") || part.startsWith("0X")) {
                return Long.parseLong(part.substring(2), 16);
            }
            if (part.length() > 1 && part.startsWith("0")
                    && part.matches("[0-7]+")) {
                return Long.parseLong(part, 8);
            }
            if (!part.matches("[0-9]+")) return null;
            return Long.parseLong(part);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final String[] EXECUTABLE_EXTS = {
            "apk", "aab", "xapk", "exe", "msi", "dmg", "pkg", "deb",
            "rpm", "sh", "bash", "bat", "cmd", "ps1", "jar", "dex",
            "so", "dll", "com", "scr", "appimage", "bin", "run"
    };

    static String extensionOf(String nameOrUrl) {
        if (nameOrUrl == null) return "";
        String s = nameOrUrl.trim().toLowerCase(java.util.Locale.US);
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        int slash = s.lastIndexOf('/');
        if (slash >= 0) s = s.substring(slash + 1);
        int dot = s.lastIndexOf('.');
        return dot >= 0 && dot < s.length() - 1
                ? s.substring(dot + 1) : "";
    }

    static boolean isExecutableName(String nameOrUrl) {
        String ext = extensionOf(nameOrUrl);
        for (String e : EXECUTABLE_EXTS) if (e.equals(ext)) return true;
        return false;
    }

    /**
     * Pure download refusal: executable/APK files never come through
     * download_file; they need the explicit inspected install path.
     */
    static String downloadBlockReason(String url, String destName,
                                      String contentType) {
        String urlReason = urlBlockReason(url);
        if (urlReason != null) return urlReason;
        if (isExecutableName(url) || isExecutableName(destName)) {
            return "تنزيل APK/ملفات تنفيذية عبر أداة التنزيل محظور. "
                    + "إذا بدك تثبّت تطبيقاً قل «ثبّت APK» واختار "
                    + "الملف بنفسك لينفحص وتوافق عليه، أو نزّله من "
                    + "Google Play الرسمي.";
        }
        if (contentType != null) {
            String base = contentType.split(";")[0].trim()
                    .toLowerCase(java.util.Locale.US);
            if (base.equals("application/vnd.android.package-archive")
                    || base.equals("application/x-msdownload")
                    || base.equals("application/x-executable")
                    || base.equals("application/x-sh")
                    || base.equals("application/x-msdos-program")) {
                return "نوع الملف تنفيذي (" + base + ")، فرفضت "
                        + "تنزيله عبر أداة التنزيل. التثبيت يتم فقط "
                        + "بمسار «ثبّت APK» المفحوص وبموافقتك.";
            }
        }
        return null;
    }

    /** Expected content family from a file name/URL, "" if unknown. */
    static String expectedTypePrefixFor(String name, String url) {
        String ext = extensionOf(name);
        if (ext.isEmpty()) ext = extensionOf(url);
        if (ext.equals("jpg") || ext.equals("jpeg") || ext.equals("png")
                || ext.equals("gif") || ext.equals("webp")
                || ext.equals("svg") || ext.equals("bmp")) {
            return "image/";
        }
        if (ext.equals("mp4") || ext.equals("webm") || ext.equals("mov")
                || ext.equals("ogv") || ext.equals("mkv")) {
            return "video/";
        }
        if (ext.equals("mp3") || ext.equals("ogg") || ext.equals("oga")
                || ext.equals("wav") || ext.equals("flac")
                || ext.equals("m4a")) {
            return "audio/";
        }
        if (ext.equals("pdf")) return "application/pdf";
        if (ext.equals("txt") || ext.equals("md")) return "text/";
        if (ext.equals("json")) return "application/json";
        if (ext.equals("zip")) return "application/zip";
        return "";
    }

    /** Magic-byte family ("image"/"video"/"audio"/"application"), or null. */
    static String magicFamily(byte[] b, int n) {
        if (b == null || n < 4) return null;
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N'
                && b[3] == 'G') return "image";
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) {
            return "image";
        }
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return "image";
        if (b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') {
            return "application";
        }
        if (b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4) {
            return "application";
        }
        if (n >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y'
                && b[7] == 'p') return "video";
        if (b[0] == 'I' && b[1] == 'D' && b[2] == '3') return "audio";
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xE0) == 0xE0) {
            return "audio";
        }
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F') {
            return n >= 12 && b[8] == 'W' ? "audio" : "image";
        }
        if ((b[0] & 0xFF) == 0x1A && (b[1] & 0xFF) == 0x45
                && (b[2] & 0xFF) == 0xDF && (b[3] & 0xFF) == 0xA3) {
            return "video";
        }
        if ((b[0] & 0xFF) == 0x7F && b[1] == 'E' && b[2] == 'L'
                && b[3] == 'F') return "application";
        if (b[0] == 'M' && b[1] == 'Z') return "application";
        return null;
    }

    /** HEAD metadata for the approval dialog: size/type if known. */
    static final class HeadInfo {
        long sizeBytes = -1;
        String contentType = "";
        String finalUrl = "";
    }

    static HeadInfo headInfo(String url) throws WebException {
        return headInfo(url, 0);
    }

    private static HeadInfo headInfo(String url, int depth)
            throws WebException {
        if (depth > MAX_REDIRECTS) {
            throw new WebException("http",
                    "روابط تحويل كثيرة، فأوقفت الفحص.");
        }
        checkHttpUrl(url);
        String block = downloadBlockReason(url, url, null);
        if (block != null) throw new WebException("bad_type", block);
        HttpURLConnection conn = null;
        try {
            throttle();
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("HEAD");
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            int code = conn.getResponseCode();
            if (code == 429) throw rateLimited();
            if (code >= 300 && code < 400) {
                String loc = conn.getHeaderField("Location");
                if (loc == null || loc.isEmpty()) {
                    throw new WebException("http",
                            "المصدر حوّلني لمكان فاضي.", code);
                }
                String next = new URL(new URL(url), loc).toString();
                // Validates https + public host before any request.
                return headInfo(next, depth + 1);
            }
            if (code < 200 || code >= 400) {
                throw new WebException("http",
                        "الخادم ردّ برقم " + code + " على فحص الرابط.",
                        code);
            }
            HeadInfo h = new HeadInfo();
            h.sizeBytes = conn.getContentLengthLong();
            h.contentType = conn.getContentType() == null
                    ? "" : conn.getContentType();
            h.finalUrl = conn.getURL().toString();
            String finalBlock = downloadBlockReason(h.finalUrl,
                    h.finalUrl, h.contentType);
            if (finalBlock != null) {
                throw new WebException("bad_type", finalBlock);
            }
            return h;
        } catch (WebException e) {
            throw e;
        } catch (Exception e) {
            throw new WebException("network",
                    "ما قدرت أفحص الرابط قبل التنزيل: " + safeMsg(e));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String cleanQuery(String query) throws WebException {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            throw new WebException("empty", "اكتب كلمات البحث أولاً.");
        }
        if (q.length() > 200) q = q.substring(0, 200);
        return q;
    }

    static boolean containsArabic(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '؀' && c <= 'ۿ') return true;
        }
        return false;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }

    private static String decode(byte[] body, String contentType) {
        String charset = "UTF-8";
        if (contentType != null) {
            Matcher m = Pattern.compile("charset=([A-Za-z0-9._-]+)")
                    .matcher(contentType);
            if (m.find()) charset = m.group(1);
        }
        try {
            return new String(body, charset);
        } catch (UnsupportedEncodingException e) {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private static String tagText(String xml, String tag) {
        Matcher m = Pattern.compile("<" + tag + "(?:\\s[^>]*)?>(.*?)</"
                        + tag + ">",
                Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    private static String stripCdata(String s) {
        String t = s == null ? "" : s.trim();
        if (t.startsWith("<![CDATA[") && t.endsWith("]]>")) {
            t = t.substring(9, t.length() - 3);
        }
        return t;
    }

    private static Object tryParseJson(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            return Json.parse(json);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map
                ? (Map<String, Object>) o
                : Collections.<String, Object>emptyMap();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object o) {
        return o instanceof List
                ? (List<Object>) o : Collections.emptyList();
    }

    private static String metaValue(Map<String, Object> meta, String key) {
        Object v = asMap(meta.get(key)).get("value");
        return v == null ? "" : String.valueOf(v).trim();
    }

    /** Drops Wikimedia utm_* tracking params from file URLs. */
    private static String stripTracking(String url) {
        if (url == null) return "";
        int q = url.indexOf("?utm_");
        return q >= 0 ? url.substring(0, q) : url;
    }

    /** "image"/"video"/"audio" by extension, null for anything else. */
    static String mediaKind(String url) {
        String u = url.toLowerCase();
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        if (u.endsWith(".jpg") || u.endsWith(".jpeg") || u.endsWith(".png")
                || u.endsWith(".gif") || u.endsWith(".webp")
                || u.endsWith(".svg")) {
            return "image";
        }
        if (u.endsWith(".webm") || u.endsWith(".mp4") || u.endsWith(".ogv")
                || u.endsWith(".mov")) {
            return "video";
        }
        if (u.endsWith(".mp3") || u.endsWith(".ogg") || u.endsWith(".oga")
                || u.endsWith(".wav") || u.endsWith(".flac")) {
            return "audio";
        }
        return null;
    }

    private static void sortMedia(List<Media> media) {
        Collections.sort(media, new Comparator<Media>() {
            @Override
            public int compare(Media a, Media b) {
                int ka = "image".equals(a.kind) ? 0 : 1;
                int kb = "image".equals(b.kind) ? 0 : 1;
                if (ka != kb) return ka - kb;
                boolean la = !a.license.isEmpty();
                boolean lb = !b.license.isEmpty();
                if (la != lb) return la ? -1 : 1;
                return 0;
            }
        });
    }

    private static void checkExtensionMatches(String fileName,
                                              String expectedTypePrefix)
            throws WebException {
        if (expectedTypePrefix == null || expectedTypePrefix.isEmpty()) {
            return;
        }
        String kind = mediaKind(fileName);
        String family = expectedTypePrefix.replace("/", "");
        if (kind != null && !kind.equals(family)) {
            throw new WebException("bad_type",
                    "امتداد الملف (" + fileName + ") ما بناسب النوع المتوقع ("
                            + expectedTypePrefix + ").");
        }
    }

    private static String collapseBlankLines(String s) {
        String[] lines = s.replace('\r', '\n').split("\n");
        StringBuilder sb = new StringBuilder();
        int blank = 0;
        for (String line : lines) {
            String t = line.replaceAll("[ \\t ]+", " ").trim();
            if (t.isEmpty()) {
                if (++blank <= 1 && sb.length() > 0) sb.append('\n');
            } else {
                blank = 0;
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    sb.append('\n');
                }
                sb.append(t);
            }
        }
        return sb.toString().trim();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max).trim() + "…";
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static String mb(long bytes) {
        return String.valueOf(Math.max(1, bytes / (1024 * 1024)));
    }

    private static String safeMsg(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }
}
