package ro.prospero.aidir.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.NewsletterSourceSort;

import java.util.Locale;

/** Binds {@code ?sort=newest} as {@link ToolSortConverter} binds the directory's sort. */
@Component
public class NewsletterSourceSortConverter implements Converter<String, NewsletterSourceSort> {

    @Override
    public NewsletterSourceSort convert(String source) {
        return NewsletterSourceSort.valueOf(source.trim().toUpperCase(Locale.ROOT));
    }
}
