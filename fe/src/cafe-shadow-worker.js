import { rasterizeCafeStaticShadows } from './cafe-static-shadows.js';
import { restoreCasterUvs } from './shadow-raster.js';

self.onmessage = ({ data }) => {
  restoreCasterUvs(data.lamp);
  restoreCasterUvs(data.floor.furniture);
  restoreCasterUvs(data.window.casters);
  for (const side of data.display.sides) restoreCasterUvs(side.casters);
  const result = rasterizeCafeStaticShadows(data);
  self.postMessage(result, [
    result.lamp.depths.buffer, result.lamp.transforms.buffer,
    result.floor.buffer, result.window.buffer, result.display.buffer
  ]);
};
