import { captureDisplayBounce, createDisplayBounce, rasterizeDisplayBounce } from './cafe-display-bounce.js';
import { captureCafeFloorShadow, createRoomFloorShadow, rasterizeCafeFloorShadow } from './cafe-floor-shadow.js';
import { captureCafeLampCasters, createCafeLampOcclusion, rasterizeCafeLampOcclusion } from './cafe-light-occlusion.js';
import { lampProjectors } from './cafe-lighting.js';
import { captureCafeWindowCasters, createCafeWindowSky, rasterizeCafeWindowOcclusion } from './cafe-window-occlusion.js';
import { createCasterCapture, serializeCasters } from './shadow-raster.js';
import { openCafeShadowCache } from './cafe-shadow-cache.js';

export function rasterizeCafeStaticShadows({ lamp, floor, window, display }) {
  return {
    lamp: rasterizeCafeLampOcclusion(lamp, lampProjectors.faces),
    floor: rasterizeCafeFloorShadow(floor),
    window: rasterizeCafeWindowOcclusion(window.casters, window.openings),
    display: rasterizeDisplayBounce(display)
  };
}

function bakeInWorker(input) {
  return new Promise((resolve, reject) => {
    const worker = new Worker(new URL('./cafe-shadow-worker.js', import.meta.url), { type: 'module' });
    const fail = () => {
      worker.terminate();
      reject(new Error('Cafe shadow worker failed'));
    };
    worker.onerror = worker.onmessageerror = fail;
    worker.onmessage = ({ data }) => {
      worker.terminate();
      resolve(data);
    };
    const { lamp, floor, window, display } = input;
    try {
      worker.postMessage({
        lamp: serializeCasters(lamp),
        floor: { ...floor, furniture: serializeCasters(floor.furniture), frame: serializeCasters(floor.frame) },
        window: { ...window, casters: serializeCasters(window.casters) },
        display: { ...display, sides: display.sides.map(side => ({ ...side, casters: serializeCasters(side.casters) })) }
      });
    } catch {
      fail();
    }
  });
}

async function bakeCafeAtlases(furnishings, ceiling, walls, openings, display) {
  const capture = createCasterCapture();
  const fullWalls = Object.values(walls).map(wall => wall.full);
  const input = {
    lamp: captureCafeLampCasters([furnishings, ceiling, ...fullWalls], capture),
    floor: captureCafeFloorShadow(furnishings, fullWalls, capture),
    window: { openings, casters: captureCafeWindowCasters(
      [furnishings, walls.front.full, walls.left.full, walls.right.full], capture) },
    display: captureDisplayBounce(display.lights, furnishings, display.width, display.front, display.back, capture)
  };
  const baked = typeof Worker === 'undefined' ? rasterizeCafeStaticShadows(input)
    : await bakeInWorker(input).catch(() => rasterizeCafeStaticShadows(input));
  const { region, size } = input.floor;
  const { front, rear, spread } = input.display;
  return { ...baked, region, size, displayLight: { front, rear, spread } };
}

export async function prepareCafeStaticShadows(furnishings, ceiling, walls, openings, display) {
  const cache = await openCafeShadowCache();
  const saved = await cache?.read().catch(() => null);
  // Capture the original parts before the caller batches and reparents the furniture.
  const baked = saved ? Promise.resolve(saved) : bakeCafeAtlases(furnishings, ceiling, walls, openings, display);
  const ready = baked.then(result => {
    if (!saved) {
      try { cache?.write(result); } catch {} // A full or unavailable cache does not affect entry.
    }
    return {
      cafeLampOcclusion: createCafeLampOcclusion(result.lamp, lampProjectors),
      roomFloorShadow: createRoomFloorShadow(result.floor, result.region, result.size),
      cafeWindowSky: createCafeWindowSky(result.window),
      cafeDisplayBounce: createDisplayBounce(result.displayLight, result.display)
    };
  }).finally(() => cache?.close());
  return { ready };
}
