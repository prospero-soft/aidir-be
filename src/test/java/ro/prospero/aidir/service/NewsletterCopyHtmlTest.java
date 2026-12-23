package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.data.ArticleBlock;
import ro.prospero.aidir.data.ArticleBlock.Inline;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NewsletterCopyHtmlTest {

    private static Inline text(String text) {
        return new Inline(text, null, false, false);
    }

    @Test
    void textIsEscaped() {
        String html = NewsletterCopyHtml.toHtml(List.of(new ArticleBlock.Paragraph(List.of(text("<script>& co")))));

        assertThat(html).contains("&lt;script&gt;&amp; co").doesNotContain("<script>");
    }

    @Test
    void runsKeepTheirStyleAndWebLinks() {
        String html = NewsletterCopyHtml.toHtml(List.of(new ArticleBlock.Paragraph(List.of(
                new Inline("bold", null, true, false),
                new Inline("both", null, true, true),
                new Inline("link", "https://example.com/a?b=1&c=2", false, false)))));

        assertThat(html).contains("<strong>bold</strong>")
                        .contains("<em><strong>both</strong></em>")
                        .contains("<a href=\"https://example.com/a?b=1&amp;c=2\"")
                        .contains(">link</a>");
    }

    @Test
    void aLinkThatIsNotToTheWebIsDroppedButItsTextKept() {
        String html = NewsletterCopyHtml.toHtml(List.of(new ArticleBlock.Paragraph(List.of(
                new Inline("click me", "javascript:alert(1)", false, false)))));

        assertThat(html).contains("click me").doesNotContain("<a ").doesNotContain("javascript");
    }

    @Test
    void listsHeadingsAndPullQuotesHaveTheirOwnElements() {
        String html = NewsletterCopyHtml.toHtml(List.of(
                new ArticleBlock.Heading("Why it matters"),
                new ArticleBlock.ListBlock(true, List.of(List.of(text("one")), List.of(text("two")))),
                new ArticleBlock.ListBlock(false, List.of(List.of(text("dot")))),
                new ArticleBlock.PullQuote("A line worth repeating")));

        assertThat(html).contains(">Why it matters</h3>")
                        .contains("<li>one</li><li>two</li></ol>")
                        .contains("<li>dot</li></ul>")
                        .contains(">A line worth repeating</blockquote>");
    }

    @Test
    void imagesAreLeftOut() {
        assertThat(NewsletterCopyHtml.toHtml(List.of(new ArticleBlock.Image(0, "A chart")))).isEmpty();
    }
}
