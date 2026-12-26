import site from "../../../data/site.json" with { type: "json" };

export { site };
export const origin = "https://" + site.domain;
export const repository = "https://github.com/" + site.repository;
