import { api } from './api.js';

const originalDrinks = { Americano_ICE: 'americano', CafeLatte_ICE: 'iced-latte' };
const drinks = {
  ...originalDrinks,
  Americano_HOT: 'hot-americano',
  CafeLatte_HOT: 'latte',
  Lemonade_ICE: 'lemonade',
  MatchaLatte_HOT: 'matcha-latte',
  MatchaLatte_ICE: 'iced-matcha-latte',
  ChocolateLatte_HOT: 'chocolate-latte',
  ChocolateLatte_ICE: 'iced-chocolate-latte'
};
const drinkTypes = Object.fromEntries(Object.entries(drinks).map(([type, id]) => [id, type]));
export const roomDrinkId = type => Object.hasOwn(drinks, type) ? drinks[type] : undefined;
export const roomDrinkType = id => Object.hasOwn(drinkTypes, id) ? drinkTypes[id] : undefined;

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

export async function submitGuestProfile(request, { signup }) {
  function submit(body) {
    if (signup) return api('/guests/signup', { method: 'POST', body });
    if (Object.values(body).some(value => value !== undefined)) return guestSettings('profile', body);
  }

  try {
    return { profile: await submit(request), submitted: request };
  } catch (error) {
    // Older servers reject the new enum values while decoding the request body.
    if (error.status !== 400 || error.message !== '요청 형식이나 입력값이 올바르지 않습니다.'
      || !request.drinkType || Object.hasOwn(originalDrinks, request.drinkType)) throw error;

    const submitted = { ...request, drinkType: undefined };
    return { profile: await submit(submitted), submitted };
  }
}
