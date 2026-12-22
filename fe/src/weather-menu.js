import { onLanguageChange, setAttribute } from './localization.js';
import { normalizeCloudAmount } from './atmosphere.js';

export function attachWeatherMenu({ initialWeather, initialCloudAmount, onWeatherChange, onCloudAmountChange }) {
  const picker = document.getElementById('weather-picker');
  const panel = document.getElementById('outside-panel');
  const trigger = document.getElementById('outside-weather');
  const menu = document.getElementById('weather-options');
  const labels = ['weather-name', 'room-weather'].map(id => document.getElementById(id));
  const icons = ['weather-icon', 'room-weather-icon'].map(id => document.getElementById(id));
  const options = [...menu.querySelectorAll('[data-weather]')];
  const cloudControl = document.getElementById('clear-cloud-control');
  const cloudAmount = document.getElementById('clear-cloud-amount');
  const cloudValue = document.getElementById('clear-cloud-value');
  let selected;

  function showCloudAmount(amount) {
    const value = normalizeCloudAmount(amount);
    cloudAmount.value = value;
    const description = value === 0 ? '없음' : value === 100 ? '많음' : value + '%';
    setAttribute(cloudAmount, 'aria-valuetext', description);
    cloudValue.value = value + '%';
    return value;
  }

  function select(weather) {
    selected = options.find(option => option.dataset.weather === weather) ?? options[0];
    const name = selected.textContent.trim();
    for (const label of labels) label.textContent = name;
    for (const icon of icons) icon.setAttribute('href', '#sky-' + selected.dataset.weather);
    for (const option of options) option.setAttribute('aria-selected', String(option === selected));
    cloudControl.hidden = selected.dataset.weather !== 'clear';
  }

  function close(returnFocus = false) {
    if (menu.inert) return;
    menu.inert = true;
    trigger.setAttribute('aria-expanded', 'false');
    if (returnFocus) trigger.focus();
  }

  function positionMenu() {
    if (menu.inert) return;
    const anchor = trigger.getBoundingClientRect();
    const { top, bottom } = panel.getBoundingClientRect();
    if (anchor.bottom <= top || anchor.top >= bottom) { close(); return; }
    const { clientWidth, clientHeight } = document.documentElement;
    const margin = 8;
    const gap = 4;
    const width = Math.min(Math.max(anchor.width, 152), clientWidth - margin * 2);
    const openAnchorRight = anchor.right - parseFloat(getComputedStyle(panel).marginLeft);
    menu.style.width = `${width}px`;
    menu.style.left = `${Math.max(margin, Math.min(openAnchorRight - width, clientWidth - width - margin))}px`;
    const above = anchor.top - gap - margin;
    const below = clientHeight - anchor.bottom - gap - margin;
    const opensAbove = below < menu.scrollHeight && above > below;
    menu.style.maxHeight = `${Math.max(0, opensAbove ? above : below)}px`;
    menu.style.top = `${opensAbove ? anchor.top - gap - menu.offsetHeight : anchor.bottom + gap}px`;
  }

  function open() {
    menu.inert = false;
    trigger.setAttribute('aria-expanded', 'true');
    positionMenu();
    selected.focus();
  }

  trigger.addEventListener('click', () => menu.inert ? open() : close(true));
  trigger.addEventListener('keydown', event => {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
    event.preventDefault();
    event.stopPropagation();
    open();
  });
  for (const [index, option] of options.entries()) {
    option.addEventListener('click', () => {
      select(option.dataset.weather);
      onWeatherChange(option.dataset.weather);
      close(true);
    });
    option.addEventListener('keydown', event => {
      if (event.key === 'Escape') {
        event.stopPropagation();
        close(true);
        return;
      }
      const positions = { ArrowDown: index + 1, ArrowUp: index - 1, Home: 0, End: options.length - 1 };
      if (!Object.hasOwn(positions, event.key)) return;
      event.preventDefault();
      event.stopPropagation();
      options[(positions[event.key] + options.length) % options.length].focus();
    });
  }
  document.addEventListener('pointerdown', event => {
    if (!picker.contains(event.target)) close();
  });
  window.addEventListener('resize', positionMenu);
  panel.addEventListener('scroll', positionMenu, { passive: true });
  cloudAmount.addEventListener('input', () => onCloudAmountChange(showCloudAmount(cloudAmount.valueAsNumber)));
  showCloudAmount(initialCloudAmount);
  picker.addEventListener('focusout', event => {
    if (!picker.contains(event.relatedTarget)) close();
  });
  select(initialWeather);
  onLanguageChange(() => {
    select(selected.dataset.weather);
    positionMenu();
  });
  return { close };
}
