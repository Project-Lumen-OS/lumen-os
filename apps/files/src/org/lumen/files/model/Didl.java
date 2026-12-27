// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.model;

import org.w3c.dom.Element;

import java.util.ArrayList;
import java.util.List;

/** DIDL-Lite (the list a DLNA media server returns for one folder): folders and items with their http resource. */
public final class Didl {
    private Didl() {}

    public static List<Entry> parse(String didl) throws Exception {
        List<Entry> out = new ArrayList<>();
        if (didl == null || didl.trim().isEmpty()) return out;
        for (Element el : Xml.children(Xml.parse(didl).getDocumentElement())) {
            String tag = Xml.local(el);
            boolean folder = tag.equals("container");
            if (!folder && !tag.equals("item")) continue;
            String id = el.getAttribute("id"), title = Xml.text(el, "title"), cls = Xml.text(el, "class");
            if (id.isEmpty()) continue;
            Resource res = resource(el);
            if (!folder && res.url.isEmpty()) continue;
            Kind k = folder ? Kind.FOLDER : cls.contains(".videoItem") ? Kind.VIDEO : cls.contains(".audioItem") ? Kind.MUSIC
                    : cls.contains(".imageItem") ? Kind.PHOTO : Kinds.ofMime(res.mime);
            if (k == Kind.OTHER) k = Kinds.of(title);
            String name = title.isEmpty() ? id : title;
            if (!folder && Kinds.ext(name).isEmpty() && Kinds.extOf(res.mime) != null) name += "." + Kinds.extOf(res.mime);
            Entry e = new Entry(name, id, k, folder ? 0 : Math.max(0, res.size), 0);
            e.url = res.url;
            e.mime = res.mime;
            out.add(e);
        }
        return out;
    }

    /** Where the bytes of an item are; {@code size} -1 when the server does not say it. */
    private record Resource(String url, String mime, long size) {}

    /** The first address over HTTP, else the first of another kind; an empty one without any. */
    private static Resource resource(Element item) {
        Resource any = new Resource("", "", -1);
        for (Element r : Xml.children(item)) {
            if (!Xml.local(r).equals("res")) continue;
            String protocol = r.getAttribute("protocolInfo");
            String[] info = protocol.split(":");
            String size = r.getAttribute("size").trim();
            Resource it = new Resource(r.getTextContent().trim(), info.length > 2 ? info[2] : "", size.matches("\\d{1,18}") ? Long.parseLong(size) : -1);
            if (protocol.startsWith("http-get")) return it;
            if (any.url.isEmpty()) any = it;
        }
        return any;
    }
}
