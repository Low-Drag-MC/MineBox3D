package com.lowdragmc.minebox3d.test.gametest;

import com.lowdragmc.minebox3d.MineBox3D;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * The mod's GameTests in Minecraft's registries: each method marked {@link GameTest} a test function and a test,
 * {@code minebox3d:<class>/<method>}, each batch a test environment of its own — Minecraft runs the tests of one
 * environment together, one environment after another.
 */
@EventBusSubscriber(modid = MineBox3D.MOD_ID)
public final class GameTests {

    private static final Identifier STRUCTURE = id("empty");

    private GameTests() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MineBox3D.MOD_ID, path);
    }

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(Registries.TEST_ENVIRONMENT_DEFINITION_TYPE, id("batch"), () -> Batch.CODEC);
        event.register(Registries.TEST_FUNCTION, registry -> methods(GameTest.class)
                .forEach(test -> registry.register(nameOf(test), helper -> run(test, helper))));
    }

    @SubscribeEvent
    public static void onRegisterGameTests(RegisterGameTestsEvent event) {
        Map<String, Holder<TestEnvironmentDefinition<?>>> batches = new HashMap<>();
        for (Method test : methods(GameTest.class)) {
            GameTest marked = test.getAnnotation(GameTest.class);
            String batch = marked.batch().isEmpty() ? "minebox3d" : marked.batch();
            event.registerTest(
                    nameOf(test),
                    new FunctionGameTestInstance(
                            ResourceKey.create(Registries.TEST_FUNCTION, nameOf(test)),
                            new TestData<>(
                                    batches.computeIfAbsent(
                                            batch, name -> event.registerEnvironment(id(name), new Batch(name))),
                                    STRUCTURE,
                                    marked.timeoutTicks(),
                                    0,
                                    true)));
        }
    }

    /** A batch of tests, and what is to run after it ({@link AfterBatch}). */
    private record Batch(String name) implements TestEnvironmentDefinition<Unit> {

        static final MapCodec<Batch> CODEC = Codec.STRING.fieldOf("name").xmap(Batch::new, Batch::name);

        @Override
        public Unit setup(ServerLevel level) {
            return Unit.INSTANCE;
        }

        @Override
        public void teardown(ServerLevel level, Unit saved) {
            for (Method after : methods(AfterBatch.class)) {
                if (after.getAnnotation(AfterBatch.class).batch().equals(name)) {
                    run(after, level);
                }
            }
        }

        @Override
        public MapCodec<Batch> codec() {
            return CODEC;
        }
    }

    /** The test classes' methods marked {@code with}, in the order of their names. */
    private static List<Method> methods(Class<? extends Annotation> with) {
        return ModList.get()
                .getModFileById(MineBox3D.MOD_ID)
                .getFile()
                .getScanResult()
                .getAnnotatedBy(with, ElementType.METHOD)
                .map(found -> found.clazz().getClassName())
                .distinct()
                .flatMap(name -> {
                    try {
                        return List.of(Class.forName(name).getDeclaredMethods()).stream();
                    } catch (ClassNotFoundException e) {
                        throw new IllegalStateException(e);
                    }
                })
                .filter(method -> method.isAnnotationPresent(with))
                .peek(method -> {
                    if (!Modifier.isStatic(method.getModifiers())) {
                        throw new IllegalStateException(method + " is not static");
                    }
                    method.setAccessible(true);
                })
                .sorted(Comparator.comparing(method -> nameOf(method).getPath()))
                .toList();
    }

    /** {@code ClientGroundGameTest.aJumpOffABodyIsAJump}: {@code client_ground/a_jump_off_a_body_is_a_jump}. */
    private static Identifier nameOf(Method test) {
        String holder = test.getDeclaringClass().getSimpleName().replaceFirst("GameTest$", "");
        return id(snake(holder) + "/" + snake(test.getName()));
    }

    private static String snake(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2")
                .replaceAll("([A-Z])([A-Z][a-z])", "$1_$2")
                .toLowerCase(Locale.ROOT);
    }

    private static void run(Method method, Object argument) {
        try {
            method.invoke(null, argument);
        } catch (InvocationTargetException e) {
            throw sneaky(e.getCause()); // a failed assertion is told by what it is
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException sneaky(Throwable thrown) throws T {
        throw (T) thrown;
    }
}
