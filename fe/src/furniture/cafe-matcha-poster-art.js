const spriteWidth = 56;
const spriteHeight = 82;

function polygon(ctx, color, points) {
  ctx.beginPath();
  ctx.moveTo(...points[0]);
  for (const point of points.slice(1)) ctx.lineTo(...point);
  ctx.closePath();
  ctx.fillStyle = color;
  ctx.fill();
}

export function drawMatchaPosterArt(ctx, x, y) {
  const sprite = Object.assign(document.createElement('canvas'), { width: spriteWidth, height: spriteHeight });
  const pixel = sprite.getContext('2d');
  const paint = (color, left, top, width, height) => {
    pixel.fillStyle = color;
    pixel.fillRect(left, top, width, height);
  };

  paint('#dddcc7', 10, 76, 37, 3);
  paint('#d1d1b8', 14, 75, 30, 4);
  paint('#c1c7a7', 17, 76, 24, 3);
  for (let row = 13; row < 73; row++) {
    const inset = Math.floor((row - 11) / 10);
    const left = 8 + inset;
    const span = 40 - inset * 2;
    const bottom = row >= 67;
    paint('#454d36', left, row, span, 1);
    paint(bottom ? '#698044' : '#809444', left + 2, row, span - 4, 1);
    paint(bottom ? '#53693d' : '#607b3e', left + span - 11, row, 9, 1);
    paint(bottom ? '#435f39' : '#516c37', left + span - 5, row, 3, 1);
    if (row < 64) {
      paint('#94a858', left + 4, row, row < 51 ? 9 : 6, 1);
      if (row < 47) paint('#a5b769', left + 5, row, row < 38 ? 5 : 3, 1);
    }
  }

  polygon(pixel, '#647738', [[9, 13], [11, 10], [17, 8], [37, 8], [44, 10], [47, 13], [45, 16], [38, 19], [17, 19], [11, 16]]);
  polygon(pixel, '#a9b77c', [[11, 12], [17, 9], [36, 9], [44, 12], [44, 14], [37, 16], [17, 16], [11, 14]]);
  const ice = [
    [13, 11, '#d6deb0'], [24, 9, '#edf0ca'], [35, 11, '#bfcf96'], [22, 14, '#d8e3b1']
  ];
  for (const [left, top, topColor] of ice) {
    polygon(pixel, '#708b4d', [[left, top + 2], [left + 5, top], [left + 10, top + 2],
      [left + 9, top + 6], [left + 4, top + 7], [left + 1, top + 5]]);
    polygon(pixel, topColor, [[left + 1, top + 2], [left + 5, top], [left + 9, top + 2], [left + 5, top + 4]]);
    paint('#f3eed4', left + 3, top + 1, 3, 1);
  }
  paint('#e9e8c5', 13, 17, 7, 1);
  paint('#eeebcf', 20, 18, 16, 1);
  paint('#d2d6a1', 36, 17, 7, 1);
  paint('#d5db9e', 11, 22, 2, 11);
  paint('#b6c479', 13, 31, 1, 9);
  polygon(pixel, '#50693b', [[34, 35], [38, 31], [41, 31], [39, 34], [37, 35], [35, 39], [33, 39]]);
  paint('#6d8746', 19, 50, 2, 4);
  paint('#9dae5c', 18, 51, 1, 5);
  paint('#4b563e', 15, 72, 26, 2);
  paint('#aab9a2', 16, 73, 24, 2);
  paint('#ded9be', 20, 74, 17, 2);
  paint('#fcf3da', 21, 74, 10, 1);

  ctx.drawImage(sprite, x, y, spriteWidth * 2, spriteHeight * 2);
}
