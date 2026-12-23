package ro.prospero.aidir.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.NewsletterFeaturedFilter;

import java.util.Locale;

/** Binds {@code ?featured=never} as {@link ToolSortConverter} binds the directory's sort. */
@Component
public class NewsletterFeaturedFilterConverter implements Converter<String, NewsletterFeaturedFilter> {

    @Override
    public NewsletterFeaturedFilter convert(String source) {
        return NewsletterFeaturedFilter.valueOf(source.trim().toUpperCase(Locale.ROOT));
    }
}
