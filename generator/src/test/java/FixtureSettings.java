import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

class FixtureSettings {
    @Retention(RetentionPolicy.RUNTIME)
    @interface Rule {
        Class<?>[] validate() default {};

        String desc() default "";

        String[] category() default {};

        boolean strict() default true;

        String[] options() default {};
    }

    @Retention(RetentionPolicy.RUNTIME)
    @interface CraftingRule {}

    static class Positive {
        public String description() {
            return "Must be positive";
        }
    }

    @CraftingRule
    @Rule(
            validate = Positive.class,
            desc = "Legacy",
            category = {"creative"})
    public static boolean enabled = true;

    static class Threshold {
        Threshold(int min, int max) {}

        public String errorMessage() {
            return "custom.range";
        }
    }

    static class Allowed extends Threshold {
        Allowed() {
            super(4, 80);
        }
    }

    @Rule(strict = false, validate = Allowed.class)
    public static int amount = 42;

    @Rule public static String dynamic = System.getProperty("os.name");

    @Rule public static Boolean boxed = false;
    @Rule public static Boolean constant = Boolean.TRUE;
    @Rule public static Integer limit = 36000;
    @Rule public static Integer computed = Integer.valueOf("42");
    @Rule public static Byte small = -8;
    @Rule public static Short medium = 512;
    @Rule public static Long large = 5000000000L;
    @Rule public static Float ratio = 1.25f;
    @Rule public static Double distance = -2.75;
    @Rule public static Character letter = 'A';
    @Rule public static Boolean unknown = Boolean.getBoolean("unavailable");
    @Rule public static boolean implicit;
    @Rule public static byte implicitByte;
    @Rule public static short implicitShort;
    @Rule public static int implicitInt;
    @Rule public static long implicitLong;
    @Rule public static float implicitFloat;
    @Rule public static double implicitDouble;
    @Rule public static char implicitChar;
    @Rule public static Boolean unassignedWrapper;
    @Rule public static boolean calculated = Boolean.getBoolean("computed");
    @Rule public static final int constantNumber = 13;

    enum Mode {
        OFF,
        FAST_MODE {},
        SLOW;
        static final Mode OTHER = OFF;
    }

    @Rule public static Mode mode = Mode.FAST_MODE;

    @Rule(
            strict = false,
            options = {"off", "slow"})
    public static Mode lenient = Mode.OFF;

    static {
        if (enabled) throw new AssertionError("Mod code executed");
    }
}
