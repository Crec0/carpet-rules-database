declare global {
    const __BUILD_INFO__: { commit: string; lastAdded: string };

    interface Umami {
        track: (
            payload: (defaults: Record<string, unknown>) => Record<string, unknown>
        ) => Promise<unknown> | void;
    }

    interface Window {
        umami?: Umami;
    }
}

export {};
