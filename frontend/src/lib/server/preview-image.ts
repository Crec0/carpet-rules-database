import { createCanvas, GlobalFonts, loadImage } from "@napi-rs/canvas";
import type { rulePreview } from "../share";

type Preview = ReturnType<typeof rulePreview>;
const width = 1200,
    height = 630,
    margin = 54;
const contentWidth = width - 2 * margin;
const logo = loadImage("static/favicon.png");
GlobalFonts.registerFromPath(
    "node_modules/@fontsource-variable/dm-sans/files/dm-sans-latin-wght-normal.woff2",
    "DM Sans"
);

// Prerender thousands of cards with a single drawing surface. Drawing and
// encoding are synchronous so no two requests can interleave on this canvas.
const canvas = createCanvas(width, height);
const ctx = canvas.getContext("2d");
const font = (size: number, bold = false) => `${bold ? 700 : 400} ${size}px "DM Sans", sans-serif`;

function wrap(text: string, max: number) {
    const lines: string[] = [];
    let line = "";
    for (const word of text.split(/\s+/)) {
        const next = line ? line + " " + word : word;
        if (ctx.measureText(next).width <= max) {
            line = next;
            continue;
        }
        if (line) {
            lines.push(line);
        }
        line = "";
        // Long commands, URLs and scripts without spaces can span several lines.
        for (const char of word) {
            if (ctx.measureText(line + char).width > max) {
                lines.push(line);
                line = "";
            }
            line += char;
        }
    }
    if (line) {
        lines.push(line);
    }
    return lines;
}

function layout(card: Preview, size: number) {
    ctx.font = font(size);
    // Pack long lists of short notes together before reducing the font any further.
    const paragraphs =
        size <= 20 && card.notes.length > 2 ? [card.notes[0], card.notes.slice(1).join(" • ")] : card.notes;
    const notes = paragraphs.map((note) => wrap(note, contentWidth));
    const line = Math.ceil(size * 1.26);
    const noteHeight = notes.reduce((h, lines) => h + lines.length * line + 5, 0);
    const detailSize = Math.min(28, size);
    ctx.font = font(detailSize, true);
    const indent = Math.ceil(Math.max(...card.details.map(([key]) => ctx.measureText(key).width))) + 36;
    ctx.font = font(detailSize);
    const details = card.details.map(([key, value]) => ({ key, lines: wrap(value, contentWidth - indent) }));
    const detailLine = Math.ceil(detailSize * 1.21);
    const detailHeight = details.reduce((h, item) => h + detailLine * item.lines.length + 8, 0);
    return { size, line, notes, noteHeight, details, detailSize, detailHeight, detailLine, indent };
}

export async function previewImage(card: Preview) {
    const icon = await logo;
    ctx.fillStyle = "#1e1f23";
    ctx.fillRect(0, 0, width, height);
    ctx.textBaseline = "top";
    ctx.drawImage(icon, margin - 4, 32, 56, 56);
    ctx.font = font(30, true);
    ctx.fillStyle = "#e1e3eb";
    ctx.fillText(card.project, margin + 68, 42, 660);
    ctx.textAlign = "right";
    ctx.font = font(25, true);
    ctx.fillStyle = "#b0b4c2";
    ctx.fillText(card.brand + "  /  " + card.publication, width - margin, 45, 360);
    ctx.textAlign = "left";
    ctx.fillStyle = "#f4f5f8";
    ctx.font = font(54, true);
    ctx.fillText(card.name, margin, 110, contentWidth);

    // Keep long notes and validators in the image whenever they fit legibly.
    let body = layout(card, 32);
    while (body.noteHeight + body.detailHeight > 370 && body.size > 18) {
        body = layout(card, body.size - 2);
    }
    const start = height - 34 - body.detailHeight;
    const availableLines = Math.max(1, Math.floor((start - 218 - body.notes.length * 5) / body.line));
    let y = 183,
        remaining = availableLines;
    ctx.font = font(body.size);
    for (const [i, lines] of body.notes.entries()) {
        ctx.fillStyle = i === 0 ? "#e1e3eb" : "#bfc3ce";
        for (const [j, line] of lines.entries()) {
            if (!remaining) {
                break;
            }
            const more = j + 1 < lines.length || i + 1 < body.notes.length;
            ctx.fillText(remaining === 1 && more ? line + "…" : line, margin, y, contentWidth);
            remaining--;
            y += body.line;
        }
        y += 5;
    }
    ctx.fillStyle = "#42454e";
    ctx.fillRect(margin, start - 19, contentWidth, 2);
    y = start;
    for (const { key, lines } of body.details) {
        ctx.font = font(body.detailSize, true);
        ctx.fillStyle = "#aeb4c3";
        ctx.fillText(key, margin, y);
        ctx.font = font(body.detailSize);
        ctx.fillStyle = "#f0f1f5";
        for (const line of lines) {
            ctx.fillText(line, margin + body.indent, y);
            y += body.detailLine;
        }
        y += 8;
    }
    return canvas.encodeSync("png", { compressionLevel: 3, filters: 8 });
}
