package ro.prospero.aidir.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.NewsletterEditionStatus;

/** Binds {@code ?status=in_review} by the status's wire name, the one the JSON carries. */
@Component
public class NewsletterEditionStatusConverter implements Converter<String, NewsletterEditionStatus> {

    @Override
    public NewsletterEditionStatus convert(String source) {
        return NewsletterEditionStatus.fromWire(source.trim());
    }
}
