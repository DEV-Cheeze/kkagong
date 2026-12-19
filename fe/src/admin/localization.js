import { getLanguage, t } from '../localization.js';
import { english } from './english.js';

export function adminText(message, values) {
  const text = getLanguage() === 'en' && Object.hasOwn(english, message) ? english[message] : message;
  return t(text, values);
}
