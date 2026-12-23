package ro.prospero.aidir.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.NewsletterContentKind;

/** Binds {@code ?kind=tool} by the kind's wire name, the one the JSON carries. */
@Component
public class NewsletterContentKindConverter implements Converter<String, NewsletterContentKind> {

    @Override
    public NewsletterContentKind convert(String source) {
        return NewsletterContentKind.fromWire(source.trim());
    }
}
