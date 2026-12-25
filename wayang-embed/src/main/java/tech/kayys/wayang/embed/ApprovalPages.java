package tech.kayys.wayang.embed;

/** The few HTML pages behind an approval link. No scripts, no external resources; every dynamic value is escaped. */
public final class ApprovalPages {

    /** Headers for every page: a link carries a bearer key in its URL, so nothing may cache it, frame it or send it on as a referrer. */
    public static final java.util.Map<String, String> HEADERS = java.util.Map.of(
            "Content-Type", "text/html; charset=utf-8",
            "Cache-Control", "no-store",
            "Referrer-Policy", "no-referrer",
            "X-Frame-Options", "DENY",
            "X-Content-Type-Options", "nosniff",
            "Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'");

    private ApprovalPages() {
    }

    public static String escape(String s) {
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> b.append(c < 0x20 && c != '\n' ? ' ' : c);
            }
        }
        return b.toString();
    }

    private static String shell(String title, String body) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<meta name=\"robots\" content=\"noindex,nofollow\"><title>" + escape(title) + "</title>"
                + "<style>body{font:16px/1.5 system-ui,sans-serif;max-width:36rem;margin:2rem auto;padding:0 1rem;color:#1a1a1a}"
                + "pre{white-space:pre-wrap;background:#f4f4f4;padding:.75rem;border-radius:6px}"
                + "button{font:inherit;padding:.6rem 1.2rem;border-radius:6px;border:1px solid #444;background:#fff;cursor:pointer}"
                + "button.go{background:#1a1a1a;color:#fff}@media(prefers-color-scheme:dark){body{background:#111;color:#eee}pre{background:#222}"
                + "button{background:#111;color:#eee;border-color:#aaa}button.go{background:#eee;color:#111}}</style></head><body>"
                + body + "</body></html>";
    }

    public static String message(String title, String text) {
        return shell(title, "<h1>" + escape(title) + "</h1><p>" + escape(text) + "</p>");
    }

    /** The confirmation a GET shows: the held text and one button that POSTs the same signed link. */
    public static String confirm(String task, boolean approve, String k, String d, String e, String s, String scope) {
        String verb = approve ? "Approve" : "Reject";
        return shell(verb + "?", "<h1>" + verb + " this?</h1><pre>" + escape(task) + "</pre>"
                + "<form method=\"post\" action=\"/approve" + (scope == null ? "" : "/" + escape(scope)) + "\">"
                + "<input type=\"hidden\" name=\"k\" value=\"" + escape(k) + "\"><input type=\"hidden\" name=\"d\" value=\"" + escape(d) + "\">"
                + "<input type=\"hidden\" name=\"e\" value=\"" + escape(e) + "\"><input type=\"hidden\" name=\"s\" value=\"" + escape(s) + "\">"
                + "<button class=\"go\" type=\"submit\">" + verb + "</button></form>"
                + "<p>Nothing happens until you press the button.</p>");
    }
}
