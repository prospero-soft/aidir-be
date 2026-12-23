package ro.prospero.aidir.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.NewsletterDealWindow;

import java.util.Locale;

/** Binds {@code ?window=running} as {@link ToolSortConverter} binds the directory's sort. */
@Component
public class NewsletterDealWindowConverter implements Converter<String, NewsletterDealWindow> {

    @Override
    public NewsletterDealWindow convert(String source) {
        return NewsletterDealWindow.valueOf(source.trim().toUpperCase(Locale.ROOT));
    }
}
