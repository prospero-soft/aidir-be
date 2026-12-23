package ro.prospero.aidir.service;

import org.springframework.web.util.HtmlUtils;
import ro.prospero.aidir.data.ArticleBlock;

import java.util.List;

/**
 * An editor's copy as email HTML. Mail clients drop stylesheets, so every element carries its style inline.
 * All text is escaped and only http(s) links are kept, so the output can go into a template unescaped. Image
 * blocks have no place in newsletter copy and are skipped.
 */
public final class NewsletterCopyHtml {
    private static final String TEXT = "margin:0 0 14px;font-size:16px;line-height:1.6;color:#1f2937;";
    private static final String HEADING = "margin:20px 0 10px;font-size:18px;line-height:1.3;color:#111827;";
    private static final String QUOTE = "margin:18px 0;padding:4px 0 4px 16px;border-left:3px solid #4f46e5;"
                                        + "font-size:18px;line-height:1.5;font-style:italic;color:#374151;";
    private static final String LIST = "margin:0 0 14px;padding-left:22px;font-size:16px;line-height:1.6;color:#1f2937;";
    private static final String LINK = "color:#4f46e5;text-decoration:underline;";

    private NewsletterCopyHtml() {
    }

    public static String toHtml(List<ArticleBlock> body) {
        StringBuilder html = new StringBuilder();
        for (ArticleBlock block : body) {
            switch (block) {
                case ArticleBlock.Paragraph p -> html.append("<p style=\"").append(TEXT).append("\">")
                                                     .append(runs(p.content())).append("</p>");
                case ArticleBlock.Heading h -> html.append("<h3 style=\"").append(HEADING).append("\">")
                                                   .append(HtmlUtils.htmlEscape(h.text())).append("</h3>");
                case ArticleBlock.PullQuote q -> html.append("<blockquote style=\"").append(QUOTE).append("\">")
                                                     .append(HtmlUtils.htmlEscape(q.text())).append("</blockquote>");
                case ArticleBlock.ListBlock l -> {
                    String tag = l.ordered() ? "ol" : "ul";
                    html.append('<').append(tag).append(" style=\"").append(LIST).append("\">");
                    l.items().forEach(item -> html.append("<li>").append(runs(item)).append("</li>"));
                    html.append("</").append(tag).append('>');
                }
                case ArticleBlock.Image i -> {
                }
            }
        }
        return html.toString();
    }

    private static String runs(List<ArticleBlock.Inline> runs) {
        StringBuilder html = new StringBuilder();
        for (ArticleBlock.Inline run : runs) {
            String text = HtmlUtils.htmlEscape(run.text());
            if (run.bold()) {
                text = "<strong>" + text + "</strong>";
            }
            if (run.italic()) {
                text = "<em>" + text + "</em>";
            }
            if (run.href() != null && ArticleBodyRules.isHttpUrl(run.href())) {
                text = "<a href=\"" + HtmlUtils.htmlEscape(run.href()) + "\" style=\"" + LINK + "\">" + text + "</a>";
            }
            html.append(text);
        }
        return html.toString();
    }
}
