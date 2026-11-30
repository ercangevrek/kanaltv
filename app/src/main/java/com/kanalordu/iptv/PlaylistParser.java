package com.kanalordu.iptv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Desteklenen biçimler:
 *  1) Standart M3U:   #EXTINF:-1 group-title="Haber",Kanal Adı   + alt satırda link
 *  2) Basit satır:    Kanal Adı | http://link
 *  3) Sadece link:    http://link   (ad olarak "Kanal N" verilir)
 */
public class PlaylistParser {

    public static List<Channel> parse(InputStream in) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        List<Channel> list = new ArrayList<Channel>();
        String line;
        String pendingName = null;
        String pendingGroup = "";
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.startsWith("\uFEFF")) line = line.substring(1);
            if (line.length() == 0) continue;

            if (line.startsWith("#EXTINF")) {
                int comma = lastTopLevelComma(line);
                pendingName = comma >= 0 ? line.substring(comma + 1).trim() : null;
                pendingGroup = attr(line, "group-title");
                continue;
            }
            if (line.startsWith("#")) continue; // diğer yorum / etiketler

            if (isUrl(line)) {
                String name = (pendingName != null && pendingName.length() > 0)
                        ? pendingName : "Kanal " + (list.size() + 1);
                list.add(new Channel(name, line, pendingGroup));
                pendingName = null;
                pendingGroup = "";
            } else if (line.contains("|")) {
                int p = line.lastIndexOf('|');
                String name = line.substring(0, p).trim();
                String url = line.substring(p + 1).trim();
                if (isUrl(url)) list.add(new Channel(name, url, ""));
            }
        }
        r.close();
        return list;
    }

    private static boolean isUrl(String s) {
        String l = s.toLowerCase();
        return l.startsWith("http://") || l.startsWith("https://") || l.startsWith("rtmp://")
                || l.startsWith("rtsp://") || l.startsWith("udp://") || l.startsWith("rtp://");
    }

    /** Tırnak içindeki virgülleri atlayarak kanal adından önceki virgülü bulur. */
    private static int lastTopLevelComma(String s) {
        boolean inQuote = false;
        int result = -1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') inQuote = !inQuote;
            else if (c == ',' && !inQuote) { result = i; break; }
        }
        return result;
    }

    private static String attr(String line, String key) {
        String k = key + "=\"";
        int i = line.indexOf(k);
        if (i < 0) return "";
        int s = i + k.length();
        int e = line.indexOf('"', s);
        return e > s ? line.substring(s, e) : "";
    }
}
