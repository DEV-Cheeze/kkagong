export const counterTop = {
  left: -4.445, split: -2.198, right: 4.445, front: -4.156, depth: 1.657,
  level: 1.182, displayLevel: .786
};

export const dessertDisplay = {
  x: -3.306, y: counterTop.displayLevel, z: counterTop.front - .45,
  width: 2.05, depth: .79, height: 1.08
};

export const bakeryDisplay = {
  x: dessertDisplay.x - .086, y: dessertDisplay.y + dessertDisplay.height, z: dessertDisplay.z - .065,
  width: 1.56, depth: .61, height: .60
};
