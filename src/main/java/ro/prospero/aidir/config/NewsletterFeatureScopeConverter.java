package ro.prospero.aidir.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.NewsletterFeatureScope;

import java.util.Locale;

/** Binds {@code ?scope=all} as {@link ToolSortConverter} binds the directory's sort. */
@Component
public class NewsletterFeatureScopeConverter implements Converter<String, NewsletterFeatureScope> {

    @Override
    public NewsletterFeatureScope convert(String source) {
        return NewsletterFeatureScope.valueOf(source.trim().toUpperCase(Locale.ROOT));
    }
}
