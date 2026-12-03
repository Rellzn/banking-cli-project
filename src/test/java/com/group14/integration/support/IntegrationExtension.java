package com.group14.integration.support;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.opentest4j.TestAbortedException;

/**
 * Starts one {@link IntegrationEnvironment} for the whole test run (stored in the root
 * context, so JUnit closes it, dropping the throwaway schema and database, after the last
 * test), resets its data before every test, and injects it into constructors, lifecycle
 * methods and test methods. Use it through {@link Integration}.
 *
 * When the environment cannot start, every integration test is skipped with the reason.
 * Tests annotated {@link RequiresMongo} are also skipped when MongoDB is unreachable.
 */
public class IntegrationExtension implements BeforeAllCallback, BeforeEachCallback, ParameterResolver {

    private static final Namespace NAMESPACE = Namespace.create(IntegrationExtension.class);
    private static final String KEY = "environment";

    @Override
    public void beforeAll(ExtensionContext context) {
        requireMongoIfAnnotated(context, environment(context));
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        IntegrationEnvironment env = environment(context);
        requireMongoIfAnnotated(context, env);
        env.reset();
    }

    @Override
    public boolean supportsParameter(ParameterContext parameter, ExtensionContext context) {
        return parameter.getParameter().getType() == IntegrationEnvironment.class;
    }

    @Override
    public Object resolveParameter(ParameterContext parameter, ExtensionContext context) {
        return environment(context);
    }

    private static IntegrationEnvironment environment(ExtensionContext context) {
        Holder holder = context.getRoot().getStore(NAMESPACE)
                .getOrComputeIfAbsent(KEY, k -> Holder.start(), Holder.class);
        if (holder.env == null) {
            throw new TestAbortedException("Integration tests skipped: " + holder.failure);
        }
        return holder.env;
    }

    private static void requireMongoIfAnnotated(ExtensionContext context, IntegrationEnvironment env) {
        boolean needsMongo = context.getElement()
                .map(e -> e.isAnnotationPresent(RequiresMongo.class))
                .orElse(false)
                || context.getTestClass()
                .map(c -> c.isAnnotationPresent(RequiresMongo.class))
                .orElse(false);
        if (needsMongo && !env.mongoAvailable()) {
            throw new TestAbortedException("Skipped, needs MongoDB: " + env.mongoUnavailableReason());
        }
    }

    /** Remembers a failed start too, so it is attempted (and its timeout paid) only once per run. */
    private static final class Holder implements ExtensionContext.Store.CloseableResource {
        final IntegrationEnvironment env;
        final String failure;

        private Holder(IntegrationEnvironment env, String failure) {
            this.env = env;
            this.failure = failure;
        }

        static Holder start() {
            try {
                return new Holder(IntegrationEnvironment.start(), null);
            } catch (IntegrationEnvironment.EnvironmentUnavailableException e) {
                return new Holder(null, e.getMessage());
            }
        }

        @Override
        public void close() {
            if (env != null) {
                env.close();
            }
        }
    }
}
