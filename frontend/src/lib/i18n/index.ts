import { site } from "../site";
import en_US from "./en_US.json";
import es_AR from "./es_AR.json";
import fi_FI from "./fi_FI.json";
import fr_FR from "./fr_FR.json";
import ja_JP from "./ja_JP.json";
import pt_BR from "./pt_BR.json";
import zh_CN from "./zh_CN.json";
import zh_TW from "./zh_TW.json";

type Messages = typeof en_US;
export const dictionaries: Record<string, Messages> = {
    en_US,
    en_GB: en_US,
    es_AR,
    fi_FI,
    fr_FR,
    ja_JP,
    pt_BR,
    zh_CN,
    zh_TW
};

function localeFor(code: string) {
    try {
        return new Intl.Locale(code.replace("_", "-")).maximize();
    } catch {
        return undefined;
    }
}

export function preferredLanguage(available: string[], preferences: readonly string[]) {
    for (const preference of preferences) {
        const locale = localeFor(preference);
        if (!locale) {
            continue;
        }
        const { language, region, script } = locale;
        const code = language + "_" + region;
        if (available.includes(code)) {
            return code;
        }
        const match = available.find(
            (item) => item.startsWith(language + "_") && localeFor(item)?.script === script
        );
        if (match) {
            return match;
        }
    }
    return "en_US";
}

export function browserLanguage(available: string[]) {
    let saved: string | null = null;
    try {
        saved = localStorage.getItem("rule-language");
    } catch {
        /* Storage may be disabled. */
    }
    return saved && available.includes(saved) ? saved : preferredLanguage(available, navigator.languages);
}

export function saveLanguage(code: string) {
    try {
        localStorage.setItem("rule-language", code);
    } catch {
        /* Storage may be disabled. */
    }
}

export function createUI(code: string) {
    const tag = dictionaries[code] ? code.replace("_", "-") : "en-US";
    const messages = dictionaries[code] ?? en_US;
    const m = {
        ...messages,
        title: site.name,
        home: messages.home.replace("{shortName}", () => site.shortName),
        aboutIntro: messages.aboutIntro.replace("{name}", () => site.name)
    };
    const number = new Intl.NumberFormat(tag).format;
    const plural = new Intl.PluralRules(tag);
    const relative = new Intl.RelativeTimeFormat(tag, { numeric: "always" });
    function format(key: keyof Messages, values: Record<string, string | number>) {
        return m[key].replace(/\{(\w+)\}/g, (_, name) => {
            const value = values[name];
            return typeof value === "number" ? number(value) : value;
        });
    }
    function count(count: number, show = false) {
        const one = plural.select(count) === "one";
        if (show) {
            return format(one ? "showOne" : "showOther", { count });
        }
        return format(one ? "countOne" : "countOther", { count });
    }
    return { m, tag, number, format, count, relative };
}

export type UI = ReturnType<typeof createUI>;
