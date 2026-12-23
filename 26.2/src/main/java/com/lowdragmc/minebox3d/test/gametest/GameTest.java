package com.lowdragmc.minebox3d.test.gametest;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A GameTest: a public static method taking a {@code GameTestHelper}, in the structure {@code minebox3d:empty}.
 * Minecraft's are entries of a registry; {@link GameTests} makes one of each method marked with this.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@interface GameTest {

    /** The tests of a batch run together, a batch after another: one of its own has the level's physics to itself. */
    String batch() default "";

    int timeoutTicks() default 100;
}
