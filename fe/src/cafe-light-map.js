import { cafeColorTemperature, cafeLightGroups, cafeTemperatureColor, ceilingLamps, counterRailZ, railBackZ, railFrontZ, railsX, room, windowRail } from './cafe-lighting.js';
import { onLanguageChange, setAttribute, setText, t } from './localization.js';

const planHalfWidth = room.halfWidth + .35;
const planBack = room.backZ - room.rear.depth - .29;
const planFront = room.frontZ + .69;
const planDepth = planFront - planBack;
const across = x => 100 * (x + planHalfWidth) / (2 * planHalfWidth);
const down = z => 100 * (z - planBack) / planDepth;
const crossRails = {
  'counter-rail': { left: -3.73, right: 3.81, z: counterRailZ }, 'window-rail': windowRail
};

function position(element, left, top, width, height) {
  element.style.left = `${left}%`;
  element.style.top = `${top}%`;
  if (width !== undefined) element.style.width = `${width}%`;
  if (height !== undefined) element.style.height = `${height}%`;
}

export function attachCafeLightMap({ current, onChange, onOpen, onClose }) {
  const get = id => document.getElementById(id);
  const opener = get('open-cafe-light-map');
  const dialog = get('cafe-light-map');
  const plan = get('cafe-light-plan');
  const controls = get('cafe-light-controls');
  const name = get('cafe-light-name');
  const power = get('cafe-light-power');
  const powerState = get('cafe-light-power-state');
  const back = get('cafe-light-all');
  const apply = get('cafe-light-apply');
  const intensity = get('cafe-light-intensity');
  const tone = get('cafe-light-tone');
  const toneCaption = get('cafe-light-tone-caption');
  const mainRoom = plan.querySelector('.cafe-light-plan-room');
  const rearRoom = plan.querySelector('.cafe-light-plan-rear');
  position(mainRoom, across(-room.halfWidth), down(room.backZ), across(room.halfWidth) - across(-room.halfWidth),
    down(room.frontZ) - down(room.backZ));
  position(rearRoom, across(room.rear.left), down(room.backZ - room.rear.depth), across(room.rear.right) - across(room.rear.left),
    down(room.backZ) - down(room.backZ - room.rear.depth));

  let selected;
  let bulkChanges = {};
  const buttons = cafeLightGroups.map(({ id, label }, group) => {
    const markers = ceilingLamps.filter(lamp => lamp.group === group);
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'cafe-light-target';
    button.dataset.light = id;
    button.setAttribute('aria-controls', controls.id);
    setAttribute(button, 'title', label);
    const crossRail = crossRails[id];
    if (group < railsX.length || crossRail) {
      const vertical = group < railsX.length;
      button.classList.add(vertical ? 'cafe-light-target-vertical' : 'cafe-light-target-horizontal');
      const start = vertical ? railBackZ : crossRail.left;
      const end = vertical ? railFrontZ : crossRail.right;
      if (vertical) position(button, across(railsX[group]), down(start), undefined, down(end) - down(start));
      else position(button, across(start), down(crossRail.z), across(end) - across(start));
      for (const { mount } of markers) {
        const marker = document.createElement('span');
        const coordinate = mount[vertical ? 2 : 0];
        marker.style.setProperty('--marker', `${100 * (coordinate - start) / (end - start)}%`);
        button.append(marker);
      }
    } else {
      const { mount: [x, , z] } = markers[0];
      button.classList.add('cafe-light-target-single');
      button.append(document.createElement('span'));
      position(button, across(x), down(z));
    }
    button.addEventListener('click', () => {
      selected = group;
      update();
    });
    plan.append(button);
    return button;
  });

  const lit = settings => settings.enabled && settings.intensity > 0;
  function update() {
    const settings = current();
    for (const [i, { id, label, pendant }] of cafeLightGroups.entries()) {
      const button = buttons[i];
      const light = settings[id];
      button.dataset.on = String(lit(light));
      const color = pendant ? `color-mix(in srgb, #f4b95e ${100 - light.white}%, #eef3ff)`
        : `rgb(${cafeTemperatureColor(light.temperature).map(value => Math.round(value * 255)).join(' ')})`;
      button.style.setProperty('--light-color', color);
      button.style.setProperty('--light-glow', `${4 + 5 * Math.sqrt(Math.min(2.5, light.intensity / 100))}px`);
      button.setAttribute('aria-pressed', String(i === selected));
      setAttribute(button, 'aria-label', '{light} ({state})', { light: t(label), state: t(lit(light) ? '켜짐' : '꺼짐') });
    }
    const group = cafeLightGroups[selected];
    const bulk = !group;
    back.hidden = bulk;
    apply.hidden = !bulk;
    apply.disabled = Object.keys(bulkChanges).length === 0;
    setText(name, group?.label ?? '전체 조명');
    const lights = bulk ? Object.values(settings) : [settings[group.id]];
    const first = lights[0];
    const allLit = lights.every(lit);
    const mixed = !allLit && lights.some(lit);
    const state = mixed ? '일부 켜짐' : allLit ? '켜짐' : '꺼짐';
    setText(powerState, state);
    setAttribute(power, 'aria-label', '{light} 전원', { light: t(group?.label ?? '전체 조명') });
    power.setAttribute('aria-checked', String(allLit));
    power.toggleAttribute('data-mixed', mixed);
    if (mixed) power.setAttribute('aria-describedby', powerState.id);
    else power.removeAttribute('aria-describedby');
    const draft = bulk ? bulkChanges : {};
    const level = draft.intensity ?? first.intensity;
    intensity.value = level;
    const usesKelvin = !group?.pendant;
    const colorKey = usesKelvin ? 'temperature' : 'white';
    const colorLights = bulk ? cafeLightGroups.filter(light => !light.pendant).map(({ id }) => settings[id]) : lights;
    const colorValue = draft[colorKey] ?? colorLights[0][colorKey];
    const range = usesKelvin ? cafeColorTemperature : { min: 0, max: 100, step: 5 };
    tone.min = range.min;
    tone.max = range.max;
    tone.step = range.step;
    tone.value = colorValue;
    setText(toneCaption, bulk ? '레일·창고 조명 색온도' : usesKelvin ? '색온도' : '조명 색');
    const mixedTone = draft[colorKey] === undefined && colorLights.some(light => light[colorKey] !== colorValue);
    const mixedLevel = draft.intensity === undefined && lights.some(light => light.intensity !== level);
    const toneLabel = mixedTone ? '값이 다름' : usesKelvin ? `${colorValue} K`
      : colorValue === 0 ? '따뜻한 색' : colorValue === 100 ? '흰색' : '흰색 {amount}%';
    const amount = { amount: colorValue };
    setText(get('cafe-light-tone-value'), toneLabel, amount);
    setAttribute(tone, 'aria-valuetext', toneLabel, amount);
    const levelLabel = mixedLevel ? '값이 다름' : `${level}%`;
    setText(get('cafe-light-intensity-value'), levelLabel);
    setAttribute(intensity, 'aria-valuetext', levelLabel);
  }

  function adjustSelected(changes) {
    const { id } = cafeLightGroups[selected];
    const settings = current();
    onChange({ ...settings, [id]: { ...settings[id], ...changes } });
    update();
  }
  function adjustAll(changesFor) {
    const settings = current();
    onChange(Object.fromEntries(cafeLightGroups.map(group => {
      const light = settings[group.id];
      return [group.id, { ...light, ...changesFor(light, group) }];
    })));
    update();
  }
  function adjustSlider(key, input) {
    if (selected !== undefined) adjustSelected({ [key]: input.valueAsNumber });
    else {
      bulkChanges[key] = input.valueAsNumber;
      update();
    }
  }
  intensity.addEventListener('input', () => adjustSlider('intensity', intensity));
  tone.addEventListener('input', () => adjustSlider(cafeLightGroups[selected]?.pendant ? 'white' : 'temperature', tone));
  back.addEventListener('click', () => {
    selected = undefined;
    update();
    intensity.focus({ preventScroll: true });
  });
  apply.addEventListener('click', () => {
    const { temperature, ...changes } = bulkChanges;
    bulkChanges = {};
    adjustAll((_, { pendant }) => pendant || temperature === undefined ? changes : { ...changes, temperature });
  });
  power.addEventListener('click', () => {
    const enabled = power.getAttribute('aria-checked') !== 'true';
    const powerChange = light => enabled ? { enabled, intensity: light.intensity || 100 } : { enabled };
    if (selected === undefined) adjustAll(powerChange);
    else adjustSelected(powerChange(current()[cafeLightGroups[selected].id]));
  });
  opener.addEventListener('click', () => {
    onOpen();
    selected = undefined;
    bulkChanges = {};
    update();
    dialog.show();
  });
  dialog.addEventListener('close', () => {
    if (document.activeElement === document.body || dialog.contains(document.activeElement)) onClose();
  });
  onLanguageChange(update);
  update();
  return {
    close() {
      if (!dialog.open) return false;
      dialog.close();
      return true;
    }
  };
}
