import { siCodeberg, siCurseforge, siGithub, siGitlab, siModrinth } from "simple-icons";

export const prerender = true;
const symbols = [siGithub, siGitlab, siCodeberg, siModrinth, siCurseforge]
    .map((icon) => `<symbol id="${icon.slug}" viewBox="0 0 24 24"><path d="${icon.path}"/></symbol>`)
    .join("");

export const GET = () =>
    new Response(`<svg xmlns="http://www.w3.org/2000/svg">${symbols}</svg>`, {
        headers: { "content-type": "image/svg+xml" }
    });
