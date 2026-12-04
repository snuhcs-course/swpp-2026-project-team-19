import { crc32, deflateSync } from "node:zlib";

/**
 * Test pictures drawn here, so no real photo is needed (photos under data/ are never used: owners agreed to their
 * use in the project, not to publishing them). The pages re-encode what they upload as JPEG, and the mock menu
 * extractor answers by file name, not by what the picture shows.
 */

type Rgb = [number, number, number];

function png(width: number, height: number, pixel: (x: number, y: number) => Rgb): Buffer {
  const rows = Buffer.alloc((width * 3 + 1) * height);
  for (let y = 0; y < height; y++) {
    const start = y * (width * 3 + 1);
    rows[start] = 0; // no filter
    for (let x = 0; x < width; x++) rows.set(pixel(x, y), start + 1 + x * 3);
  }
  const chunk = (type: string, data: Buffer) => {
    const body = Buffer.concat([Buffer.from(type, "ascii"), data]);
    const out = Buffer.alloc(body.length + 8);
    out.writeUInt32BE(data.length, 0);
    body.copy(out, 4);
    out.writeUInt32BE(crc32(body), body.length + 4);
    return out;
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header.set([8, 2, 0, 0, 0], 8); // 8-bit RGB
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk("IHDR", header),
    chunk("IDAT", deflateSync(rows)),
    chunk("IEND", Buffer.alloc(0)),
  ]);
}

export interface UploadFile {
  name: string;
  mimeType: string;
  buffer: Buffer;
}

/**
 * A bar's photo: a warm room with a counter and a few bottles. Each `variant` gives a different picture, since the
 * API refuses a photo the bar already has.
 */
export function barPhoto(variant = 1): UploadFile {
  const buffer = png(640, 480, (x, y) => {
    if (y > 340) return [92, 58, 34]; // counter
    const bottle = (x + variant * 23) % 80 > 30 && (x + variant * 23) % 80 < 50 && y > 220 && y < 340;
    if (bottle) return [40 + (x % 160), (120 + variant * 40) % 256, 60];
    return [180 - Math.floor(y / 6), 120 - Math.floor(y / 8), (60 + variant * 50) % 256];
  });
  return { name: `e2e-bar-${variant}.png`, mimeType: "image/png", buffer };
}

/**
 * A menu board: light lines on a dark board, like rows of names and prices. The mock extractor reads a file
 * whose name contains "sample" as its short sample menu (backend/app/adapters/extraction.py).
 */
export function menuBoardPhoto(name = "e2e-sample-menu.png"): UploadFile {
  const buffer = png(600, 800, (x, y) => {
    const row = Math.floor((y - 60) / 60);
    const inRow = y >= 60 && (y - 60) % 60 < 18 && row < 11;
    const name = x > 50 && x < 300 + ((row * 37) % 120);
    const price = x > 460 && x < 550;
    return inRow && (name || price) ? [235, 230, 210] : [28, 32, 30];
  });
  return { name, mimeType: "image/png", buffer };
}
