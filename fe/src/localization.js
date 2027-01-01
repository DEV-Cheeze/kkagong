import { english } from './english.js';

const preference = 'kkagong-language-v1';
const translatedAttributes = ['alt', 'aria-description', 'aria-label', 'content', 'data-tooltip', 'placeholder', 'title'];
const textBindings = new WeakMap();
const attributeBindings = new WeakMap();
const listeners = new Set();

function languagePreference(value) {
  return value === 'en' || value === 'ko' ? value : 'system';
}

function resolveLanguage(choice) {
  if (choice !== 'system') return choice;
  const locales = navigator.languages?.length ? navigator.languages : [navigator.language];
  for (const locale of locales) {
    const code = locale?.split('-')[0].toLowerCase();
    if (code === 'ko' || code === 'en') return code;
  }
  return 'en';
}

let choice = 'system';
try { choice = languagePreference(localStorage.getItem(preference)); } catch {}
let language = resolveLanguage(choice);

export function getLanguage() {
  return language;
}

export function locale() {
  return language === 'en' ? 'en-US' : 'ko-KR';
}

export function t(message, values) {
  const text = language === 'en' && Object.hasOwn(english, message) ? english[message] : message;
  return values ? text.replace(/\{(\w+)\}/g, (token, name) => String(values[name] ?? token)) : text;
}

export function seatLabel(name) {
  const parts = /^(.*) (\d+)$/.exec(name);
  return parts ? t(parts[1]) + ' ' + parts[2] : t(name);
}

function formatWithLanguage(Formatter, options) {
  const formatters = new Map();
  return {
    format(value) {
      if (!formatters.has(language)) formatters.set(language, new Formatter(locale(), options));
      return formatters.get(language).format(value);
    }
  };
}

export function localizedDate(options) {
  return formatWithLanguage(Intl.DateTimeFormat, options);
}

export function localizedNumber(options) {
  return formatWithLanguage(Intl.NumberFormat, options);
}

export function onLanguageChange(listener) {
  listeners.add(listener);
}

export function setText(element, message, values) {
  const last = t(message, values);
  if (element.firstChild?.data !== last || element.childNodes.length !== 1) element.textContent = last;
  if (element.firstChild && Object.hasOwn(english, message)) {
    textBindings.set(element.firstChild, { message, values, last });
  }
}

export function setAttribute(element, attribute, message, values) {
  const last = t(message, values);
  element.setAttribute(attribute, last);
  if (!attributeBindings.has(element)) attributeBindings.set(element, new Map());
  const bindings = attributeBindings.get(element);
  if (Object.hasOwn(english, message)) bindings.set(attribute, { message, values, last });
  else bindings.delete(attribute);
}

function walk(root, visit) {
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT);
  for (let node = walker.currentNode; node; node = walker.nextNode()) visit(node);
}

// Only original markup and template copies are registered here. Content supplied by a guest
// or fetched from the café is never matched against the translation catalog.
function bindMarkup(root) {
  walk(root, node => {
    if (node.nodeType === Node.TEXT_NODE) {
      const message = node.data.trim();
      if (!Object.hasOwn(english, message)) return;
      const offset = node.data.indexOf(message);
      const before = node.data.slice(0, offset);
      const after = node.data.slice(offset + message.length);
      const last = before + t(message) + after;
      textBindings.set(node, { message, before, after, last });
      if (node.data !== last) node.data = last;
      return;
    }

    if (node.nodeType !== Node.ELEMENT_NODE) return;
    for (const attribute of translatedAttributes) {
      const message = node.getAttribute(attribute);
      if (message && Object.hasOwn(english, message)) setAttribute(node, attribute, message);
    }
  });
}

export function cloneLocalized(template) {
  const element = template.content.firstElementChild.cloneNode(true);
  bindMarkup(element);
  return element;
}

function refreshMarkup() {
  walk(document.documentElement, node => {
    const text = textBindings.get(node);
    if (text && node.data === text.last) {
      text.last = (text.before ?? '') + t(text.message, text.values) + (text.after ?? '');
      if (node.data !== text.last) node.data = text.last;
    }
    for (const [attribute, binding] of attributeBindings.get(node) ?? []) {
      if (node.getAttribute(attribute) !== binding.last) continue;
      binding.last = t(binding.message, binding.values);
      if (node.getAttribute(attribute) !== binding.last) node.setAttribute(attribute, binding.last);
    }
  });
}

export function initializeLanguage() {
  const selectors = document.querySelectorAll('[data-language-select]');
  document.documentElement.lang = language;
  bindMarkup(document.documentElement);
  for (const selector of selectors) selector.value = choice;

  function apply(value) {
    choice = languagePreference(value);
    for (const selector of selectors) selector.value = choice;
    const next = resolveLanguage(choice);
    if (next === language) return;
    language = next;
    document.documentElement.lang = next;
    refreshMarkup();
    for (const listener of listeners) listener();
  }

  for (const selector of selectors) {
    selector.addEventListener('change', () => {
      const value = languagePreference(selector.value);
      try {
        if (value === 'system') localStorage.removeItem(preference);
        else localStorage.setItem(preference, value);
      } catch {}
      apply(value);
    });
  }
  window.addEventListener('storage', event => {
    if (event.key === preference || event.key === null) apply(event.newValue);
  });
  window.addEventListener('languagechange', () => {
    if (choice === 'system') apply(choice);
  });
}
