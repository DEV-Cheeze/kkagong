const pixel = 3;
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
const curlStops = [0, .38, .76, 1.15, Math.PI / 2, 1.79, 2.06, 2.37, 2.67, Infinity];
const tapSlop = 6;

const clamp = (value, min, max) => Math.min(max, Math.max(min, value));
const smooth = value => value * value * (3 - 2 * value);
const across = ({ x, y }, axis) => x * axis.x + y * axis.y;

function direction(x, y) {
  const length = Math.hypot(x, y);
  return { x: -x / length, y: -y / length };
}

function trim(points, axis, line, side) {
  const result = [];
  for (const [index, point] of points.entries()) {
    const next = points[(index + 1) % points.length];
    const from = side * (across(point, axis) - line);
    const to = side * (across(next, axis) - line);
    if (from >= 0) result.push(point);
    if ((from >= 0) === (to >= 0)) continue;
    const t = from / (from - to);
    result.push({ x: point.x + t * (next.x - point.x), y: point.y + t * (next.y - point.y) });
  }
  return result;
}

function clipPolygon(points) {
  return 'polygon(' + points.map(({ x, y }) => x.toFixed(2) + 'px ' + y.toFixed(2) + 'px').join(',') + ')';
}

function tracePixelRows(context, points) {
  const rows = points.map(point => point.y / pixel);
  const first = Math.ceil(Math.min(...rows) - .5);
  const last = Math.ceil(Math.max(...rows) - .5);
  for (let row = first; row < last; row++) {
    const y = (row + .5) * pixel;
    const crossings = [];
    for (const [index, point] of points.entries()) {
      const next = points[(index + 1) % points.length];
      if ((point.y > y) === (next.y > y)) continue;
      const t = (y - point.y) / (next.y - point.y);
      crossings.push(Math.ceil((point.x + t * (next.x - point.x)) / pixel - .5));
    }
    crossings.sort((a, b) => a - b);
    for (let i = 0; i + 1 < crossings.length; i += 2) {
      const left = crossings[i], right = crossings[i + 1];
      context.rect(left * pixel, row * pixel, (right - left) * pixel, pixel);
    }
  }
}

function createCurl(letter) {
  const paper = letter.parentElement;
  const bounds = letter.getBoundingClientRect();
  const { width, height } = bounds;
  if (!width || !height) return null;
  const margin = Math.ceil(Math.max(width, height) * .7 / pixel) * pixel;
  const canvas = document.createElement('canvas');
  const context = canvas.getContext('2d');
  if (!context) return null;
  canvas.className = 'cheer-page-curl';
  canvas.setAttribute('aria-hidden', 'true');
  canvas.width = Math.ceil((width + margin * 2) / pixel);
  canvas.height = Math.ceil((height + margin * 2) / pixel);
  Object.assign(canvas.style, {
    left: -margin + 'px', top: -margin + 'px', width: canvas.width * pixel + 'px', height: canvas.height * pixel + 'px'
  });
  context.setTransform(1 / pixel, 0, 0, 1 / pixel, margin / pixel, margin / pixel);
  context.imageSmoothingEnabled = false;
  // The paper artwork already has a folded corner. Match its outer edge when the curl lifts.
  const foldX = width * 111 / 144;
  const foldY = height * 135 / 168;
  const corners = [
    { x: 0, y: 0 }, { x: width, y: 0 }, { x: width, y: foldY },
    { x: foldX, y: height }, { x: 0, y: height }
  ];
  paper.append(canvas);
  paper.setAttribute('data-peeling', '');
  const radius = Math.min(37, width * .11);
  const span = axis => Math.max(...corners.map(point => across(point, axis)));

  function clear() {
    context.clearRect(-margin, -margin, canvas.width * pixel, canvas.height * pixel);
  }

  function resist(stretch) {
    clear();
    letter.style.clipPath = '';
    const art = letter.querySelector('.cheer-paper-art');
    if (!stretch || !art?.naturalWidth) return;
    const x = art.naturalWidth * 111 / 144;
    const y = art.naturalHeight * 135 / 168;
    // The crease stays anchored while the free tip stretches a few pixels.
    context.drawImage(art, x, y, art.naturalWidth - x, art.naturalHeight - y,
      foldX, foldY, width - foldX, height - foldY + stretch);
  }

  function paint(progress, axis, pull) {
    const crease = span(axis) * (1 - progress);
    const flat = trim(corners, axis, crease, -1);
    letter.style.clipPath = flat.length >= 3 ? clipPolygon(flat) : 'inset(50%)';

    function naturalOffset(distance) {
      const arc = Math.max(0, distance - crease);
      const angle = Math.min(Math.PI * .89, arc / radius);
      const tail = Math.max(0, arc - angle * radius);
      const reach = radius * Math.sin(angle) + tail * Math.cos(angle);
      const lift = radius * (1 - Math.cos(angle)) + tail * Math.sin(angle) * .27;
      const shift = reach - arc - lift * .19;
      return { x: axis.x * shift, y: axis.y * shift };
    }

    const gripDistance = pull ? across(pull.grip, axis) : crease;
    const gripOffset = naturalOffset(gripDistance);
    const offset = distance => {
      const natural = naturalOffset(distance);
      const follow = pull ? smooth(clamp((distance - crease) / Math.max(1, gripDistance - crease), 0, 1)) * pull.weight : 0;
      return {
        x: natural.x + (pull ? (pull.x - gripOffset.x) * follow : 0),
        y: natural.y + (pull ? (pull.y - gripOffset.y) * follow : 0)
      };
    };
    const band = (start, end) => {
      let area = trim(corners, axis, crease + start * radius, 1);
      if (Number.isFinite(end)) area = trim(area, axis, crease + end * radius, -1);
      return area;
    };
    const project = point => {
      const { x, y } = offset(across(point, axis));
      return { x: point.x + x, y: point.y + y };
    };

    clear();
    context.beginPath();
    for (let i = 1; i < curlStops.length; i++) {
      const area = band(curlStops[i - 1], curlStops[i]);
      if (area.length < 3) continue;
      tracePixelRows(context, area.map(project));
    }
    context.fillStyle = '#e6c47d';
    context.fill();
  }

  return {
    span, paint, resist,
    // Keep the crease moving along the pull axis until the opaque sheet clears the canvas.
    endProgress: axis => 1 + (margin * (axis.x + axis.y) + radius + pixel) / span(axis),
    remove() {
      canvas.remove();
      letter.style.clipPath = '';
      paper.removeAttribute('data-peeling');
    }
  };
}

export function attachCheerPagePeel({ letter, corner, hasNext, preview, clearPreview, advance }) {
  let curl;
  let drag;
  let frame = 0;
  let showingPreview = false;
  const defaultAxis = direction(-1, -1);

  function setPreview(visible) {
    if (visible === showingPreview) return;
    showingPreview = visible;
    if (visible) preview();
    else clearPreview();
  }

  function resetCurl() {
    curl?.remove();
    curl = undefined;
    setPreview(false);
  }

  function cancel() {
    cancelAnimationFrame(frame);
    frame = 0;
    drag = undefined;
    resetCurl();
  }

  function prepare() {
    curl ??= createCurl(letter);
    return Boolean(curl);
  }

  function settle(from, axis, pull, complete) {
    const end = complete ? curl.endProgress(axis) : 0;
    const duration = complete ? 320 + 150 * (end - from) : 210;
    let start;
    function animate(now) {
      start ??= now;
      const elapsed = clamp((now - start) / duration, 0, 1);
      const eased = complete ? smooth(elapsed) : 1 - (1 - elapsed) ** 3;
      const amount = from + (end - from) * eased;
      curl.paint(amount, axis, pull && { ...pull, weight: 1 - eased });
      if (elapsed < 1) frame = requestAnimationFrame(animate);
      else {
        cancel();
        if (complete) advance();
      }
    }
    frame = requestAnimationFrame(animate);
  }

  function releaseTension(stretch) {
    let start;
    function animate(now) {
      start ??= now;
      const progress = clamp((now - start) / 140, 0, 1);
      curl.resist(stretch * (1 - progress) ** 2);
      if (progress < 1) frame = requestAnimationFrame(animate);
      else cancel();
    }
    frame = requestAnimationFrame(animate);
  }

  function turn() {
    if (drag || frame) return;
    if (!hasNext() || reducedMotion.matches || !prepare()) advance();
    else {
      setPreview(true);
      settle(0, defaultAxis, null, true);
    }
  }

  corner.addEventListener('pointerdown', event => {
    if (event.button !== 0 || !event.isPrimary || frame || drag || !hasNext()) return;
    const bounds = letter.getBoundingClientRect();
    const { clientX, clientY } = event;
    corner.setPointerCapture(event.pointerId);
    drag = {
      id: event.pointerId, startX: clientX, startY: clientY,
      grip: { x: clientX - bounds.left, y: clientY - bounds.top },
      progress: 0, stretch: 0, moved: false
    };
  });
  function updateDrag(event) {
    if (drag?.id !== event.pointerId) return;
    const dx = event.clientX - drag.startX, dy = event.clientY - drag.startY;
    drag.moved ||= Math.hypot(dx, dy) >= tapSlop;
    if (!drag.moved || reducedMotion.matches) return;
    // Pull only inward. A pointer below the paper can still draw the fold to the left.
    const x = Math.min(0, dx), y = Math.min(0, dy);
    const distance = Math.hypot(x, y);
    if (distance < tapSlop) {
      drag.progress = 0;
      drag.stretch = dy > 0 ? 2 * pixel * dy / (dy + 13) : 0;
      if (drag.stretch && prepare()) {
        setPreview(false);
        curl.resist(drag.stretch);
      } else resetCurl();
      return;
    }
    if (!prepare()) return;
    setPreview(true);
    drag.stretch = 0;
    drag.axis = direction(x, y);
    drag.progress = clamp(distance / (curl.span(drag.axis) * 1.16), 0, .95);
    drag.pull = { x, y, grip: drag.grip, weight: 1 };
    curl.paint(drag.progress, drag.axis, drag.pull);
  }
  corner.addEventListener('pointermove', updateDrag);
  corner.addEventListener('pointerup', event => {
    if (drag?.id !== event.pointerId) return;
    updateDrag(event);
    const { axis, progress, pull, moved, stretch } = drag;
    drag = undefined;
    if (!moved) turn();
    else if (curl && progress) settle(progress, axis, pull, progress >= .24);
    else if (curl && stretch) releaseTension(stretch);
    else resetCurl();
  });
  for (const eventName of ['pointercancel', 'lostpointercapture']) {
    corner.addEventListener(eventName, event => {
      if (drag?.id === event.pointerId) cancel();
    });
  }
  corner.addEventListener('click', event => {
    if (event.detail === 0) turn();
  });
  window.addEventListener('resize', cancel);
  return { turn, cancel, get active() { return showingPreview; } };
}
