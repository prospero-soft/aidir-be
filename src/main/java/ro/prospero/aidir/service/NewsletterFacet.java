package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import ro.prospero.aidir.data.FacetCount;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * One filter of the picker's sidebar. {@code filter} narrows the content to any of the selected values, and
 * {@code counts} counts the content under a condition by value, so the sidebar can show what picking each
 * value would leave.
 */
public record NewsletterFacet(String param,
                              Function<List<String>, Condition> filter,
                              BiFunction<DSLContext, Condition, List<FacetCount>> counts) {
}
