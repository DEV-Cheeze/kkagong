import { api } from './api.js';

const drinks = { Americano_ICE: 'americano', CafeLatte_ICE: 'iced-latte' };
const drinkTypes = Object.fromEntries(Object.entries(drinks).map(([type, id]) => [id, type]));

export function guestProfile(profile) {
  return {
    nickname: profile.nickname,
    avatar: profile.characterType === 'Default_Male' ? 'man' : 'woman',
    order: drinks[profile.drinkType] ?? ''
  };
}

export function profileRequest({ nickname, avatar, order }) {
  return {
    nickname: nickname?.length <= 12 ? nickname : undefined,
    characterType: avatar ? (avatar === 'man' ? 'Default_Male' : 'Default_Female') : undefined,
    drinkType: drinkTypes[order]
  };
}

export const readGuest = () => api('/guests/me', { method: 'POST' });
export const guestSettings = (path, body) => api('/guests/me/' + path, { method: 'PATCH', body });
