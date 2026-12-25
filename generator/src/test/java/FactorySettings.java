class RuleFactory {
    static <T> Builder create(Class<T> type, String name, T value) {
        return new Builder();
    }

    static Builder of(String name, int value) {
        return new Builder();
    }

    static <T extends Enum<T>> Builder of(String name, T value) {
        return new Builder();
    }

    static class Builder {
        Builder addCategories(String... names) {
            return this;
        }

        Builder setLenient() {
            return this;
        }

        Builder addValidator(java.util.function.Supplier<String> message) {
            return this;
        }

        Object build() {
            return this;
        }
    }
}

class FactorySettings {
    enum Mode {
        FIRST,
        SECOND
    }

    static Object mode = RuleFactory.of("mode", Mode.SECOND).setLenient().build();
    static Object enabled = RuleFactory.create(Boolean.class, "enabled", false).build();
    static Object boxed = RuleFactory.create(Boolean.class, "boxed", Boolean.FALSE).build();
    static Object letter = RuleFactory.create(Character.class, "letter", 'A').build();
    static Object rule =
            RuleFactory.of("speed", 42)
                    .addCategories("test")
                    .addValidator(() -> "Must be positive")
                    .setLenient()
                    .build();
}
