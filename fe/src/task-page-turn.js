const diagonal = Math.SQRT1_2;
const pixel = 2;
const duration = 970;
const frameCount = 10;

function along(point) {
  return (point.x + point.y) * diagonal;
}

function cut(points, edge, keepSign) {
  const result = [];
  for (let index = 0; index < points.length; index++) {
    const from = points[index];
    const to = points[(index + 1) % points.length];
    const distance = (along(from) - edge) * keepSign;
    const nextDistance = (along(to) - edge) * keepSign;
    if (distance >= 0) result.push(from);
    if ((distance >= 0) === (nextDistance >= 0)) continue;
    const part = distance / (distance - nextDistance);
    result.push({ x: from.x + (to.x - from.x) * part, y: from.y + (to.y - from.y) * part });
  }
  return result;
}

function tornOutline(points, edge) {
  const result = [];
  for (let index = 0; index < points.length; index++) {
    const from = points[index];
    const to = points[(index + 1) % points.length];
    result.push(from);
    if (Math.abs(along(from) - edge) > .01 || Math.abs(along(to) - edge) > .01) continue;
    // Give the diagonal cut irregular, square teeth like the perforation.
    const steps = Math.floor(Math.abs(to.x - from.x) / 5);
    let lastY = from.y;
    for (let step = 1; step < steps; step++) {
      const part = step / steps;
      const x = Math.round(from.x + (to.x - from.x) * part);
      const depth = [0, 2, 1, 3][step % 4];
      const y = Math.round(from.y + (to.y - from.y) * part + depth);
      result.push({ x, y: lastY }, { x, y });
      lastY = y;
    }
    if (steps > 1) result.push({ x: to.x, y: lastY });
  }
  return result;
}

function project(point, crease, radius) {
  const distance = Math.max(0, along(point) - crease);
  const bend = Math.min(Math.PI, distance / radius);
  const tail = Math.max(0, distance - radius * Math.PI);
  const rise = radius * (1 - Math.cos(bend)) + tail * .19;
  const spread = radius * Math.sin(bend) - tail * .92 - distance;
  return {
    x: point.x + spread * diagonal - rise * .22,
    y: point.y + spread * diagonal - rise * .53,
    rise
  };
}

function trace(context, points, shiftX = 0, shiftY = 0) {
  for (let index = 0; index < points.length; index++) {
    const { x, y } = points[index];
    if (index === 0) context.moveTo(x + shiftX, y + shiftY);
    else context.lineTo(x + shiftX, y + shiftY);
  }
  context.closePath();
}

const curlBands = [
  [0, .33, '#e8c58c'], [.32, .67, '#f7deb1'], [.66, 1.01, '#ffefc9'],
  [1.00, 1.37, '#fff4d7'], [1.36, 1.73, '#e6c38d'], [1.72, 2.11, '#dcb77e'],
  [2.10, 2.55, '#ecd09c'], [2.54, 3.15, '#f4dcb0'], [3.14, Infinity, '#ffe7b9']
];

function drawCurl(context, corners, crease, radius, width, height) {
  const strips = [];
  for (const [start, end, color] of curlBands) {
    let area = cut(corners, crease + start * radius, 1);
    if (Number.isFinite(end)) area = cut(area, crease + end * radius, -1);
    if (area.length < 3) continue;
    strips.push({ area, color, points: area.map(point => project(point, crease, radius)) });
  }
  // The lifted paper casts a moving shadow over the page underneath it.
  context.save();
  context.beginPath();
  context.rect(0, 0, width, height);
  context.clip();
  for (const [x, y, tint] of [[7, 12, '#5b402b20'], [3, 7, '#5b402b30']]) {
    context.beginPath();
    for (const { points } of strips) trace(context, points, x, y);
    context.fillStyle = tint;
    context.fill();
  }
  context.restore();

  for (const { area, color, points } of strips) {
    context.beginPath();
    trace(context, points);
    context.fillStyle = color;
    context.fill();

    // Bend the page's ruled lines along the same cylinder as the paper.
    context.save();
    context.clip();
    const top = Math.min(...area.map(point => point.y));
    const bottom = Math.max(...area.map(point => point.y));
    context.strokeStyle = '#9f714b53';
    context.lineWidth = 1;
    for (let y = 27 + Math.max(0, Math.ceil((top - 27) / 28)) * 28; y <= bottom; y += 28) {
      const first = project({ x: 0, y }, crease, radius);
      const last = project({ x: width, y }, crease, radius);
      context.beginPath();
      context.moveTo(first.x, first.y);
      for (let x = 7; x < width; x += 7) {
        const point = project({ x, y }, crease, radius);
        context.lineTo(point.x, point.y);
      }
      context.lineTo(last.x, last.y);
      context.stroke();
    }
    context.restore();
  }
}

export function peelTaskPage(windowNode, paper, changePage) {
  const width = paper.offsetWidth;
  const height = paper.offsetHeight;
  const front = paper.cloneNode(true);
  const oldScroll = paper.querySelector('.task-sheet').scrollTop;
  front.removeAttribute('id');
  for (const element of front.querySelectorAll('[id]')) element.removeAttribute('id');

  const layer = document.createElement('div');
  layer.className = 'task-page-lift';
  layer.inert = true;
  layer.setAttribute('aria-hidden', 'true');
  front.classList.add('task-page-front');
  front.style.width = width + 'px';
  front.style.height = height + 'px';

  const canvas = document.createElement('canvas');
  canvas.className = 'task-page-curl';
  const margin = 124;
  canvas.width = Math.ceil((width + margin * 2) / pixel);
  canvas.height = Math.ceil((height + margin * 2) / pixel);
  canvas.style.cssText = 'left:-' + margin + 'px;top:-' + margin + 'px;width:' + canvas.width * pixel
    + 'px;height:' + canvas.height * pixel + 'px';
  const context = canvas.getContext('2d');
  changePage();
  if (!context || !width || !height) return null;

  const newHeight = paper.offsetHeight;
  function fitPage(visibleHeight) {
    const size = Math.round(visibleHeight);
    if (newHeight > height) {
      windowNode.style.height = size + 'px';
      paper.style.clipPath = 'inset(0 0 ' + (newHeight - size) + 'px 0)';
    } else if (newHeight < height) {
      paper.style.minHeight = size + 'px';
    }
  }
  fitPage(height);
  layer.append(front, canvas);
  windowNode.append(layer);
  front.querySelector('.task-sheet').scrollTop = oldScroll;
  context.setTransform(1 / pixel, 0, 0, 1 / pixel, margin / pixel, margin / pixel);

  const corners = [{ x: 0, y: 0 }, { x: width, y: 0 }, { x: width, y: height }, { x: 0, y: height }];
  const range = along(corners[2]);
  const radius = Math.max(19, Math.min(42, height * .27));
  let start;
  let frame;
  let renderedFrame = -1;

  function remove() {
    cancelAnimationFrame(frame);
    layer.remove();
    paper.style.minHeight = '';
    paper.style.clipPath = '';
    windowNode.style.height = '';
  }

  function paint(progress) {
    const sweep = .5 - .5 * Math.cos(progress * Math.PI);
    const crease = range * (1 - sweep) - radius * 2.2 * sweep ** 4;
    const flat = tornOutline(cut(corners, crease, -1), crease);
    front.hidden = flat.length < 3;
    if (!front.hidden) front.style.clipPath = 'polygon(' + flat.map(({ x, y }) => x.toFixed(1) + 'px ' + y.toFixed(1) + 'px').join(',') + ')';

    context.clearRect(-margin, -margin, canvas.width * pixel, canvas.height * pixel);
    drawCurl(context, corners, crease, radius, width, height);
    if (newHeight > height && progress > .29) {
      const revealed = Math.min(1, (progress - .29) / .44);
      fitPage(height + (newHeight - height) * revealed);
    } else if (newHeight < height && progress > .78) {
      const settling = (progress - .78) / .22;
      fitPage(height + (newHeight - height) * settling);
    }
  }

  function animate(now) {
    start ??= now;
    const elapsed = now - start;
    if (elapsed >= duration) {
      remove();
      return;
    }
    const next = Math.floor(elapsed * frameCount / duration);
    if (next !== renderedFrame) {
      renderedFrame = next;
      paint(next / frameCount);
    }
    frame = requestAnimationFrame(animate);
  }
  frame = requestAnimationFrame(animate);
  return remove;
}
