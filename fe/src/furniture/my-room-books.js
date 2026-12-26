import { box, groupAt, roundedBlock } from '../scene-mesh.js';

export function bookPile(parent, x, y, z, colors, width, depth) {
  for (const [i, color] of colors.entries()) {
    const book = groupAt(parent, x + i * .034, y + i * .069, z - i * .027, i % 2 ? .115 : -.091);
    const w = width - i * .035;
    roundedBlock(book, color, 0, .033, 0, w, .066, depth, .031);
    box(book, '#e6d5b8', 0, .033, depth / 2 + .002, w - .061, .035, .007, false);
    box(book, '#c4af92', 0, .033, depth / 2 + .008, w - .075, .006, .005, false);
  }
}

export function uprightBook(parent, x, z, h, w, color, lean = 0) {
  const book = groupAt(parent, x, .058, z);
  book.rotation.z = lean;
  box(book, '#e5d6b7', 0, h / 2, 0, w, h - .038, .268);
  for (const side of [-1, 1]) box(book, color, side * (w / 2 + .008), h / 2, -.010, .017, h, .292);
  box(book, color, 0, h / 2, .137, w + .030, h, .031);
  box(book, '#cfb687', 0, h * .73, .154, w * .68, .023, .010, false);
}
