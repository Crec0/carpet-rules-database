import { cards, languages, projectName, versions } from "#lib/server/catalog.js";
import { statistics } from "#lib/server/statistics.js";

export const load = () => ({ ...statistics(cards, projectName, versions), languages, versions });
