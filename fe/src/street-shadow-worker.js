import { bakeStreetShadow } from './street-sunlight.js';
import { restoreCasterUvs } from './shadow-raster.js';

let casters;
self.onmessage = ({ data }) => {
  if (data.casters) {
    casters = data.casters;
    restoreCasterUvs(casters);
  }
  const depth = bakeStreetShadow(casters, data.matrices);
  self.postMessage(depth, [depth.buffer]);
};
