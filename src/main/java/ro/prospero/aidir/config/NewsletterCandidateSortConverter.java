package ro.prospero.aidir.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.NewsletterCandidateSort;

import java.util.Locale;

/** Binds {@code ?sort=score} as {@link ToolSortConverter} binds the directory's sort. */
@Component
public class NewsletterCandidateSortConverter implements Converter<String, NewsletterCandidateSort> {

    @Override
    public NewsletterCandidateSort convert(String source) {
        return NewsletterCandidateSort.valueOf(source.trim().toUpperCase(Locale.ROOT));
    }
}
