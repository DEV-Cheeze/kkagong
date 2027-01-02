import { createLaptop, laptopFootprint } from './laptop.js';
import { createTablet, tabletFootprint } from './tablet.js';
import { paperBookFootprint } from './paper-book.js';
import { createWorkbook } from './workbook.js';
import { createNotebook } from './notebook.js';
import { createLegalPad, legalPadFootprint } from './legal-pad.js';
import { createHardcoverBook, hardcoverBookFootprint } from './hardcover-book.js';

export const tabletopProps = {
  laptop: { create: createLaptop, footprint: laptopFootprint },
  tablet: { create: createTablet, footprint: tabletFootprint },
  workbook: { create: createWorkbook, footprint: paperBookFootprint },
  notebook: { create: createNotebook, footprint: paperBookFootprint },
  'legal-pad': { create: createLegalPad, footprint: legalPadFootprint },
  'hardcover-book': { create: createHardcoverBook, footprint: hardcoverBookFootprint }
};
