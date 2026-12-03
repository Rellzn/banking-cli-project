package com.group14.integration.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Marks a test class that runs against real PostgreSQL (and, with {@link RequiresMongo},
 * MongoDB). Tagged "integration", so the fast unit tests can be run on their own with
 * {@code mvn test -DexcludedGroups=integration}, or only these with {@code -Dgroups=integration}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Tag("integration")
@ExtendWith(IntegrationExtension.class)
public @interface Integration {
}
