const cubeLayout = [
  { across: .27, depth: .77, width: 30, phase: 1.2, flip: true },
  { across: .68, depth: .57, width: 33, phase: 2.9 },
  { across: .49, depth: .29, width: 30, phase: 4.1, flip: true },
  { across: .21, depth: 0, width: 31, phase: .4 },
  { across: .49, depth: .04, width: 34, phase: 2.4, flip: true },
  { across: .80, depth: .02, width: 32, phase: 5.3 }
];

// Coordinates match the tumbler sprite and its slightly tapered inner walls.
const coffeeTop = 19;
const coffeeBottom = 164;
const innerLeft = y => 5 + y * 7 / coffeeBottom;
const innerRight = y => 103 - y * 7 / coffeeBottom;
const clamp = (value, min, max) => Math.min(max, Math.max(min, value));

function layer(width, height) {
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  return canvas.getContext('2d');
}

function makeIceSprites(image) {
  if (!image.naturalWidth) return [];
  const size = Math.max(image.naturalWidth, image.naturalHeight) + 8;
  return [-.17, -.06, .06, .17].map(angle => {
    const source = layer(size, size);
    source.imageSmoothingEnabled = false;
    source.translate(size / 2, size / 2);
    source.rotate(angle);
    source.drawImage(image, -image.naturalWidth / 2, -image.naturalHeight / 2);
    const original = source.getImageData(0, 0, size, size);
    return ['air', 'wet', 'deep'].map(medium => {
      const context = layer(size, size);
      const pixels = context.createImageData(size, size);
      for (let index = 0; index < pixels.data.length; index += 4) {
        const alpha = original.data[index + 3];
        if (alpha < 20) continue;
        const red = original.data[index];
        const green = original.data[index + 1];
        const blue = original.data[index + 2];
        const light = (red * .25 + green * .55 + blue * .2) / 255;
        const reflection = light ** 2;
        const glint = clamp((light - .68) * 2.7, 0, 1);
        if (medium === 'air') {
          pixels.data[index] = 96 + 126 * light + 23 * glint;
          pixels.data[index + 1] = 135 + 104 * light;
          pixels.data[index + 2] = 166 + 76 * light;
          pixels.data[index + 3] = alpha * (.08 + .79 * reflection);
        } else {
          const nearSurface = medium === 'wet';
          pixels.data[index] = 46 + light * (nearSurface ? 136 : 87);
          pixels.data[index + 1] = 23 + light * (nearSurface ? 100 : 65);
          pixels.data[index + 2] = 18 + light * (nearSurface ? 74 : 52);
          pixels.data[index + 3] = alpha * (.07 + (nearSurface ? .66 : .53) * reflection);
        }
      }
      context.putImageData(pixels, 0, 0);
      return context.canvas;
    });
  });
}

function makeCoffeeTexture(width, height) {
  const texture = layer(width, height);
  const pixels = texture.createImageData(width, height);
  const colors = [[40, 17, 12], [48, 19, 13], [58, 22, 15], [70, 27, 16], [85, 34, 19], [103, 44, 25], [126, 56, 30]];
  for (let y = 0; y < height; y++) {
    const left = innerLeft(y);
    const span = innerRight(y) - left;
    for (let x = 0; x < width; x++) {
      const across = (x - left) / span;
      const sides = Math.min(1, Math.abs(across - .49) * 2) ** 3;
      const ripples = Math.sin(x * .13 + y * .11) * .66 + Math.cos(y * .12 - x * .09) * .47;
      const dither = ((x & 1) + 2 * ((x + y) & 1)) * .23;
      const tone = clamp(Math.floor(1.35 + 3.5 * sides + ripples + dither - y / height), 0, colors.length - 1);
      const offset = (y * width + x) * 4;
      pixels.data.set(colors[tone], offset);
      pixels.data[offset + 3] = 255;
    }
  }
  texture.putImageData(pixels, 0, 0);
  return texture.canvas;
}

function cubePositions(level, time, rise, motion, rattle, iceFraction) {
  const left = innerLeft(level);
  const span = innerRight(level) - left;
  return cubeLayout.slice(0, Math.ceil(cubeLayout.length * iceFraction)).map(cube => {
    const swaying = Math.sin(time * (cube.depth > .1 ? 3.1 : 4.3) + cube.phase) * motion;
    const drift = Math.sin(time * 2.7 - cube.phase);
    const knock = rattle * Math.cos(cube.phase);
    const x = left + span * cube.across + drift * (1.6 + rise) * motion + 4.5 * knock;
    const bob = swaying * (1.5 + rise * 1.6) - 3.2 * knock;
    const y = Math.min(coffeeBottom - cube.width * .36, level + cube.depth * (coffeeBottom - level) + bob + 4);
    const tilt = clamp(swaying + 1.5 * knock, -1, 1);
    return { ...cube, x, y, angle: Math.round((tilt + 1) * 1.5) };
  });
}

function waterProfile(level, time, rise, cubes, motion, rattle) {
  const left = Math.ceil(innerLeft(level));
  const right = Math.floor(innerRight(level));
  const back = [];
  const front = [];
  const waves = [];
  for (let x = left; x <= right; x++) {
    const across = (x - left) / (right - left);
    const curve = Math.sqrt(Math.max(0, 1 - (across * 2 - 1) ** 2));
    const slosh = (across - .5) * (Math.sin(time * 4.2) * (2.4 + rise * 4) * motion + rattle * 5);
    const swell = Math.sin(across * 7.8 - time * 3.4) * (.65 + rise * .9) * motion;
    const wake = cubes.reduce((height, cube) => {
      if (cube.depth > .1) return height;
      const distance = Math.abs(x - cube.x);
      return height + Math.sin(distance * .55 - time * 6 + cube.phase) * Math.max(0, 1 - distance / 15) * .65;
    }, 0) * motion;
    const height = level + slosh + swell + wake;
    const meniscus = 2.3 * (1 - curve) ** 2;
    back[x] = Math.round(height - curve * 5 - meniscus);
    front[x] = Math.max(back[x] + 1, Math.round(height + curve * 5.5 - meniscus));
    waves[x] = swell + wake;
  }
  return { left, right, back, front, waves };
}

function drawLiquid(context, texture, profile, time) {
  const { left, right, back, front, waves } = profile;
  const bottomLeft = innerLeft(coffeeBottom);
  const bottomRight = innerRight(coffeeBottom);
  // Draw narrow strips so the surface keeps the pixel grid while it changes shape.
  for (let x = left; x <= right; x++) {
    const across = (x - left) / (right - left);
    const sideFraction = x < bottomLeft ? (bottomLeft - x) / (bottomLeft - left) :
      x > bottomRight ? (x - bottomRight) / (right - bottomRight) : 0;
    const edge = 5 * Math.abs(2 * across - 1) ** 3;
    const bottom = Math.round(coffeeBottom - sideFraction * (coffeeBottom - back[x]) - edge);
    if (bottom > back[x]) context.drawImage(texture, x, back[x], 1, bottom - back[x], x, back[x], 1, bottom - back[x]);
    const sheen = Math.max(0, Math.sin(across * 12 + time * 1.5) * .55 + .43 - across * .36);
    const depth = front[x] - back[x];
    for (let pixel = 0; pixel <= depth; pixel++) {
      const y = back[x] + pixel;
      if (y >= bottom) break;
      const near = pixel / depth;
      const ripple = Math.cos(across * 32 - time * 4.4 + waves[x] * .8 + near * 6);
      const glimmer = Math.max(0, 1 - Math.abs(near - (.49 + waves[x] * .07)) * 4) * Math.max(0, ripple);
      const light = 10 + 22 * sheen + 33 * glimmer + (pixel === 0 ? 13 * sheen : 0) - 6 * near;
      context.fillStyle = `rgb(${Math.round(64 + light)}, ${Math.round(25 + light * .59)}, ${Math.round(15 + light * .31)})`;
      context.fillRect(x, y, 1, 1);
    }
  }
}

function drawIce(context, sprites, cubes, profile, height, time) {
  if (!sprites.length) return;
  for (const cube of cubes) {
    const width = cube.width + 6; // The atlas has padding around each cube.
    const x = Math.round(cube.x - width / 2);
    const y = Math.round(cube.y - width / 2);
    const forms = sprites[cube.angle];
    const light = Math.sin(time * 2.8 + cube.phase);
    const surfaceX = profile && clamp(Math.round(cube.x), profile.left, profile.right);
    const waterline = profile ? profile.back[surfaceX] + Math.round((profile.front[surfaceX] - profile.back[surfaceX]) * .56) : height;

    for (const [medium, top, bottom] of [[0, 0, waterline], [cube.depth > .25 ? 2 : 1, waterline, height]]) {
      const visibleTop = Math.max(top, y);
      const visibleBottom = Math.min(bottom, y + width);
      if (visibleBottom <= visibleTop) continue;
      const image = forms[medium];
      const sourceTop = Math.round((visibleTop - y) * image.height / width);
      const sourceBottom = Math.round((visibleBottom - y) * image.height / width);
      context.save();
      context.translate(x + (cube.flip ? width : 0), visibleTop);
      if (cube.flip) context.scale(-1, 1);
      context.globalAlpha = .78 + (light + 1) * .11;
      context.drawImage(image, 0, sourceTop, image.width, sourceBottom - sourceTop, medium ? 1 : 0, 0, width, visibleBottom - visibleTop);
      context.restore();
    }
  }
}

function drawFrontReflections(context, profile, time) {
  const { left, right, front, waves } = profile;
  for (let x = left; x <= right; x++) {
    const across = (x - left) / (right - left);
    const reflection = Math.cos(across * 23 - time * 3.5 + waves[x]) + .42 * Math.sin(across * 9 + time * 1.3);
    if (reflection < .48 && across > .07 && across < .94) continue;
    const strength = clamp((reflection + .2) * .33, .14, .57);
    context.fillStyle = `rgba(235, 151, 83, ${strength})`;
    context.fillRect(x, front[x], 1, 1);
  }
}

export function createEntryCoffeeArt(canvas, iceImage, { linearFill = false } = {}) {
  const { width, height } = canvas;
  const context = canvas.getContext('2d');
  const coffeeLevel = percent => coffeeBottom - (coffeeBottom - coffeeTop) * (percent / 100) ** (linearFill ? 1 : .86);
  if (!context) return percent => coffeeLevel(percent) / height;

  const texture = makeCoffeeTexture(width, height);
  const sprites = makeIceSprites(iceImage);
  const cavity = new Path2D('M5 11 L15 5 H93 L103 11 L96 157 L92 164 H16 L12 157 Z');
  context.imageSmoothingEnabled = false;

  return (percent, time, rise = 0, settling, iceFraction = 1) => {
    const level = coffeeLevel(percent);
    const motion = (1 - (settling ?? 0)) ** 2;
    const rattle = motion * Math.sin((settling ?? 0) * Math.PI * 5);
    const cubes = cubePositions(level, time, rise, motion, rattle, iceFraction);
    const profile = percent > (linearFill ? 0 : .5) ? waterProfile(level, time, rise, cubes, motion, rattle) : null;

    context.clearRect(0, 0, width, height);
    context.save();
    context.clip(cavity);
    if (profile) drawLiquid(context, texture, profile, time);
    drawIce(context, sprites, cubes, profile, height, time);
    if (profile) drawFrontReflections(context, profile, time);
    context.restore();

    // The percentage label sits beside the right wall of the glass.
    const waterline = profile ? (profile.back[profile.right] + profile.front[profile.right]) / 2 : level;
    return waterline / height;
  };
}
