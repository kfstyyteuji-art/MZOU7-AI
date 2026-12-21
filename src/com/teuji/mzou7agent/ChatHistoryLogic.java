package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v20 chat history (pure logic): the current conversation is
 * kept exactly as left (no automatic welcome message on open),
 * «محادثة جديدة» archives it into the history and opens an
 * empty conversation quietly — the fox stays, no greeting.
 * Encoding is length-prefixed so Arabic text/newlines survive.
 */
final class ChatHistoryLogic {

    private ChatHistoryLogic() {}

    static final class Conversation {
        long startedAt;
        String title = "";      // v24 rename (empty = derived)
        boolean pinned;         // v24 pinned to top
        boolean archived;       // v24 archived section
        final List<String> texts = new ArrayList<String>();
        final List<Integer> kinds = new ArrayList<Integer>();
        /** v23: per-message media "image|uri" / "video|uri" / "". */
        final List<String> medias = new ArrayList<String>();

        boolean isEmpty() { return texts.isEmpty(); }

        void add(String text, int kind, String media) {
            texts.add(text == null ? "" : text);
            kinds.add(kind);
            medias.add(media == null ? "" : media);
        }

        String mediaAt(int i) {
            return i >= 0 && i < medias.size()
                    && medias.get(i) != null ? medias.get(i) : "";
        }

        void trimTo(int max) {
            while (texts.size() > max) {
                texts.remove(0);
                if (!kinds.isEmpty()) kinds.remove(0);
                if (!medias.isEmpty()) medias.remove(0);
            }
        }

        String titleAr() {
            if (title != null && !title.trim().isEmpty()) {
                return title.trim();
            }
            for (int i = 0; i < texts.size(); i++) {
                if (kinds.get(i) == 0) {
                    String t = texts.get(i)
                            .replace("🧑 أنت: ", "").trim();
                    if (!t.isEmpty()) {
                        return t.length() > 42
                                ? t.substring(0, 42) + "…" : t;
                    }
                    String m = mediaAt(i);
                    if (m.startsWith("video|")) return "🎬 فيديو";
                    if (m.startsWith("image|")) return "🖼 صورة";
                }
            }
            return "محادثة (" + texts.size() + " رسالة)";
        }
    }

    static String encode(Conversation c) {
        if (c == null) return "";
        StringBuilder sb = new StringBuilder();
        String ttl = c.title == null ? "" : c.title;
        sb.append("V24 ").append(c.startedAt).append(' ')
                .append(c.pinned ? 1 : 0).append(' ')
                .append(c.archived ? 1 : 0).append(' ')
                .append(ttl.length()).append(':').append(ttl)
                .append('\n');
        for (int i = 0; i < c.texts.size(); i++) {
            String t = c.texts.get(i) == null ? "" : c.texts.get(i);
            String m = c.mediaAt(i);
            sb.append(c.kinds.get(i)).append(':')
                    .append(t.length()).append(':').append(t)
                    .append(m.length()).append(':').append(m);
        }
        return sb.toString();
    }

    static Conversation decode(String raw) {
        Conversation c = new Conversation();
        if (raw == null || raw.isEmpty()) return c;
        int nl = raw.indexOf('\n');
        if (nl < 0) return c;
        String head = raw.substring(0, nl).trim();
        boolean v23 = head.startsWith("V23 ");
        boolean v24 = head.startsWith("V24 ");
        try {
            if (v24) {
                String rest = head.substring(4);
                String[] parts = rest.split(" ", 4);
                c.startedAt = Long.parseLong(parts[0]);
                c.pinned = "1".equals(parts[1]);
                c.archived = "1".equals(parts[2]);
                int colon = parts[3].indexOf(':');
                c.title = colon >= 0
                        ? parts[3].substring(colon + 1) : "";
                v23 = true; // media encoding same as v23
            } else {
                c.startedAt = Long.parseLong(
                        v23 ? head.substring(4).trim() : head);
            }
        } catch (Exception e) {
            return c;
        }
        int pos = nl + 1;
        while (pos < raw.length()) {
            int colon1 = raw.indexOf(':', pos);
            if (colon1 < 0) break;
            int colon2 = raw.indexOf(':', colon1 + 1);
            if (colon2 < 0) break;
            try {
                int kind = Integer.parseInt(
                        raw.substring(pos, colon1));
                int len = Integer.parseInt(
                        raw.substring(colon1 + 1, colon2));
                int start = colon2 + 1;
                int end = Math.min(raw.length(), start + len);
                String text = raw.substring(start, end);
                pos = end;
                String media = "";
                if (v23) {
                    int colon3 = raw.indexOf(':', pos);
                    if (colon3 < 0) break;
                    int mlen = Integer.parseInt(
                            raw.substring(pos, colon3));
                    int mstart = colon3 + 1;
                    int mend = Math.min(raw.length(), mstart + mlen);
                    media = raw.substring(mstart, mend);
                    pos = mend;
                }
                c.add(text, kind, media);
            } catch (Exception e) {
                break;
            }
        }
        return c;
    }

    /** Archive list encoding: count + length-prefixed entries. */
    static String encodeArchive(List<Conversation> list) {
        StringBuilder sb = new StringBuilder();
        if (list == null) return "0";
        sb.append(list.size());
        for (Conversation c : list) {
            String enc = encode(c);
            sb.append('\n').append(enc.length()).append(':')
                    .append(enc);
        }
        return sb.toString();
    }

    static List<Conversation> decodeArchive(String raw) {
        List<Conversation> out = new ArrayList<Conversation>();
        if (raw == null || raw.isEmpty()) return out;
        int nl = raw.indexOf('\n');
        int count;
        try {
            count = Integer.parseInt(
                    (nl < 0 ? raw : raw.substring(0, nl)).trim());
        } catch (Exception e) {
            return out;
        }
        int pos = nl < 0 ? raw.length() : nl + 1;
        for (int i = 0; i < count && pos < raw.length(); i++) {
            int colon = raw.indexOf(':', pos);
            if (colon < 0) break;
            try {
                int len = Integer.parseInt(
                        raw.substring(pos, colon));
                int start = colon + 1;
                int end = Math.min(raw.length(), start + len);
                out.add(decode(raw.substring(start, end)));
                pos = end + 1; // skip newline
            } catch (Exception e) {
                break;
            }
        }
        return out;
    }

    /** New chat: archive current (if any), return empty one. */
    static Conversation startNew(List<Conversation> archive,
                                 Conversation current, long now) {
        if (current != null && !current.isEmpty()) {
            archive.add(0, current);
            while (archive.size() > 30) {
                archive.remove(archive.size() - 1);
            }
        }
        Conversation fresh = new Conversation();
        fresh.startedAt = now;
        return fresh;
    }
}
