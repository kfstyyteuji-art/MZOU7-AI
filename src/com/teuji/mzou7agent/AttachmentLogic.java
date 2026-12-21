package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v23 attachment staging (pure logic). Picking a photo/video
 * only stages a preview above the composer; nothing is sent
 * or analysed until the user presses send himself.
 */
final class AttachmentLogic {

    private AttachmentLogic() {}

    static final class Pending {
        String uri;
        boolean copying = false;
        final String kind; // image | video
        Pending(String uri, String kind) {
            this.uri = uri == null ? "" : uri;
            this.kind = "video".equals(kind) ? "video" : "image";
        }
        String mediaString() { return kind + "|" + uri; }
    }

    static final class Staging {
        final List<Pending> items = new ArrayList<Pending>();
        boolean sent = false;

        void stage(String uri, String kind) {
            if (uri == null || uri.isEmpty()) return;
            for (Pending p : items) {
                if (p.uri.equals(uri)) return;
            }
            items.add(new Pending(uri, kind));
            sent = false;
        }

        void removeAt(int index) {
            if (index >= 0 && index < items.size()) {
                items.remove(index);
            }
        }

        boolean isEmpty() { return items.isEmpty(); }
        int size() { return items.size(); }

        /** Analysis may start only from the explicit send press. */
        boolean mayAnalyze() { return sent && !items.isEmpty(); }

        /** Pressing send snapshots the staged items and clears. */
        List<Pending> pressSend() {
            sent = true;
            List<Pending> out = new ArrayList<Pending>(items);
            items.clear();
            return out;
        }
    }

    static String kindOfMediaString(String media) {
        if (media == null) return "";
        int bar = media.indexOf('|');
        if (bar <= 0) return "";
        String k = media.substring(0, bar);
        return ("image".equals(k) || "video".equals(k)) ? k : "";
    }

    static String uriOfMediaString(String media) {
        if (media == null) return "";
        int bar = media.indexOf('|');
        return bar < 0 ? "" : media.substring(bar + 1);
    }

    static String kindForMime(String mime, String name) {
        int k = MediaAnalyzer.kindForMime(mime, name);
        if (k == MediaAnalyzer.KIND_VIDEO) return "video";
        if (k == MediaAnalyzer.KIND_IMAGE) return "image";
        return "";
    }
}
