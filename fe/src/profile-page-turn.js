const duration = 480;
const frameCount = 10;
const pixel = 2;

export function copyProfilePage(paper) {
  const front = paper.cloneNode(true);
  const canvases = front.querySelectorAll('canvas');
  for (const [i, canvas] of paper.querySelectorAll('canvas').entries()) {
    if (canvas.width && canvas.height) canvases[i].getContext('2d')?.drawImage(canvas, 0, 0);
  }
  for (const element of front.querySelectorAll('[id]')) element.removeAttribute('id');
  front.classList.add('profile-turn-front');
  front.inert = true;
  front.setAttribute('aria-hidden', 'true');
  const { padding, background } = getComputedStyle(paper);
  front.style.padding = padding;
  front.style.background = background;
  const heading = '.profile-history-heading';
  const paperHeading = paper.querySelector(heading);
  if (paperHeading) front.querySelector(heading).style.paddingRight = getComputedStyle(paperHeading).paddingRight;
  return { front, scrollTop: paper.scrollTop };
}

function bendPageFront(front, width, height, reach, rise, bow, opening) {
  const scale = Math.abs(reach) / width;
  const bend = Math.abs(2 * bow / scale);
  const curveY = height / 2 - bend * rise / width;
  // Match the clipped edge of the live page copy to the curved edge on the canvas.
  const outline = opening
    ? `M0 0H${width}Q${width - bend} ${curveY} ${width} ${height}H0Z`
    : `M0 0H${width}V${height}H0Q${bend} ${curveY} 0 0Z`;
  front.style.clipPath = `path("${outline}")`;
  const skew = (opening ? -rise : rise) / width;
  const left = opening ? 0 : width * (1 - scale);
  const top = opening ? 0 : -rise;
  front.style.transform = `matrix(${scale},${skew},0,1,${left},${top})`;
}

function drawSheet(context, phase, height, span, rightEdge, recordWidth, maxRise, opening, front) {
  const lift = Math.sin(phase * Math.PI);
  const rise = lift * maxRise;
  const hinge = rightEdge - span;
  const direction = opening ? 1 : -1;
  const reach = direction * Math.cos(phase * Math.PI) * span;
  const edge = hinge + reach;
  // Both corners share an x coordinate. The bow keeps the entire edge on one side of the spine.
  const bow = direction * Math.min(span * .2 * lift ** 2, Math.abs(reach) * .45);
  const showFront = Boolean(front) && phase < .5 && Math.abs(reach) >= pixel;
  if (front) {
    front.hidden = !showFront;
    if (showFront) bendPageFront(front, span, height, reach, rise, bow, opening);
  }
  const edgeTop = -rise * (showFront ? 1 : 1.24);
  const edgeBottom = height - rise * (showFront ? 1 : .76);
  const recordLeft = rightEdge - recordWidth;
  const shadowEnd = Math.min(rightEdge, Math.max(hinge, edge, edge - bow) + 11 * lift + rise * .4);
  if (lift > 0 && shadowEnd > recordLeft) {
    const shadow = context.createLinearGradient(recordLeft, 0, shadowEnd, 0);
    shadow.addColorStop(0, 'rgba(91,64,43,' + (lift * .23) + ')');
    shadow.addColorStop(1, '#5b402b00');
    context.fillStyle = shadow;
    context.fillRect(recordLeft, 0, shadowEnd - recordLeft, height);
  }

  if (Math.abs(reach) < pixel) {
    context.fillStyle = '#a4825d';
    context.fillRect(hinge - pixel / 2, edgeTop, pixel, height - edgeTop);
    return;
  }

  const paper = context.createLinearGradient(hinge, 0, edge, 0);
  paper.addColorStop(0, '#e0c39e');
  paper.addColorStop(.2, '#f8e9c8');
  paper.addColorStop(.76, '#fff1d4');
  paper.addColorStop(1, '#eed7b0');
  context.beginPath();
  context.moveTo(hinge, 0);
  context.lineTo(edge, edgeTop);
  context.quadraticCurveTo(edge - 2 * bow, (edgeTop + edgeBottom) / 2, edge, edgeBottom);
  context.lineTo(hinge, height);
  context.closePath();
  context.fillStyle = paper;
  context.fill();
  context.lineWidth = 2;
  context.strokeStyle = '#9b7854';
  context.stroke();

  context.beginPath();
  for (let y = 24; y < height; y += 25) {
    const position = y / height;
    const rowEdge = edge - 4 * bow * position * (1 - position);
    context.moveTo(hinge, y);
    context.lineTo(rowEdge, edgeTop + (edgeBottom - edgeTop) * position);
  }
  context.lineWidth = 1.2;
  context.strokeStyle = '#a97b544f';
  context.stroke();
}

export function curlProfilePage(sheet, width, closedWidth, opening, onFinish, { previousPage, previousLeft, fixedSpread = false } = {}) {
  const height = sheet.offsetHeight;
  if (!width || !closedWidth || !height) return null;
  const maxRise = Math.max(0, Math.min(width * .16, height * .1, (window.innerHeight - height) * .32));
  const margin = 12 + Math.ceil(maxRise * 1.24);
  const canvas = document.createElement('canvas');
  canvas.className = 'profile-fold';
  canvas.setAttribute('aria-hidden', 'true');
  canvas.width = Math.ceil((2 * width + 2 * margin) / pixel);
  canvas.height = Math.ceil((height + 2 * margin) / pixel);
  const context = canvas.getContext('2d');
  if (!context) return null;
  const front = previousPage?.front;
  const left = previousLeft?.front;

  const canvasWidth = canvas.width * pixel;
  const canvasHeight = canvas.height * pixel;
  const originX = (canvasWidth - 2 * width) / 2;
  canvas.style.width = canvasWidth + 'px';
  canvas.style.height = canvasHeight + 'px';
  canvas.style.top = -margin + 'px';
  context.setTransform(1 / pixel, 0, 0, 1 / pixel, originX / pixel, margin / pixel);
  if (left) {
    left.classList.replace('profile-turn-front', 'profile-turn-left');
    left.style.width = width + 'px';
    left.style.height = height + 'px';
    sheet.append(left);
    left.scrollTop = previousLeft.scrollTop;
  }
  sheet.append(canvas);
  if (front) {
    front.style.left = opening ? '50%' : '0';
    front.style.width = width + 'px';
    front.style.height = height + 'px';
    sheet.append(front);
    front.scrollTop = previousPage.scrollTop;
  }

  let started;
  let frame;
  let rendered = 0;

  function remove() {
    cancelAnimationFrame(frame);
    canvas.remove();
    front?.remove();
    left?.remove();
    sheet.style.removeProperty('--turn-book-width');
    sheet.style.removeProperty('--turn-page-width');
  }

  function paint(step) {
    const phase = step / frameCount;
    const progress = opening ? phase : 1 - phase;
    const spread = Math.min(1, progress * 2);
    const settleSpine = opening ? 1 - (1 - spread) ** 2 : spread ** 2 * (3 - 2 * spread);
    const span = fixedSpread ? width : closedWidth + (width - closedWidth) * settleSpine;
    const bookWidth = fixedSpread ? 2 * width : closedWidth + (2 * width - closedWidth) * settleSpine;
    // Grow the frame around the center while the leaf moves onto the new spine.
    sheet.style.setProperty('--turn-book-width', bookWidth + 'px');
    sheet.style.setProperty('--turn-page-width', span + 'px');
    context.clearRect(-originX, -margin, canvasWidth, canvasHeight);
    drawSheet(context, phase, height, span, width + bookWidth / 2, width, maxRise, opening, front);
  }

  function animate(now) {
    started ??= now;
    const step = Math.floor((now - started) * frameCount / duration);
    if (step >= frameCount) {
      remove();
      onFinish();
      return;
    }
    if (step !== rendered) {
      paint(step);
      rendered = step;
    }
    frame = requestAnimationFrame(animate);
  }
  paint(0);
  frame = requestAnimationFrame(animate);
  return remove;
}
