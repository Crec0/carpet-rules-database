const relative = new Intl.RelativeTimeFormat("en", { numeric: "always" });
const local = new Intl.DateTimeFormat(undefined, {
    year: "numeric",
    month: "short",
    day: "numeric",
    hour: "numeric",
    minute: "2-digit",
    second: "2-digit",
    timeZoneName: "short"
});

const minute = 60_000;
const day = 1440 * minute;
const units = [
    ["year", 365 * day],
    ["month", 30 * day],
    ["week", 7 * day],
    ["day", day],
    ["hour", 60 * minute],
    ["minute", minute]
] as const;

export function relativeTime(timestamp: number, now: number, formatter = relative, justNow = "just now") {
    const delta = timestamp - now;
    for (const [unit, duration] of units) {
        if (Math.abs(delta) >= duration) {
            return formatter.format(Math.trunc(delta / duration), unit);
        }
    }
    return justNow;
}

export function localTime(timestamp: number) {
    return `${local.format(timestamp)} (${local.resolvedOptions().timeZone})`;
}
