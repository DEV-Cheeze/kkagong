import { api } from './api.js';

const origins = { google: 'https://accounts.google.com', kakao: 'https://kauth.kakao.com' };
const loginResults = ['LOGGED_IN', 'SIGNUP_REQUIRED', 'LINK_REQUIRED'];
const flowKey = 'kkagong-social-flow-v1';
const accountKey = 'kkagong-social-account-v1';
const startError = '소셜 인증을 시작하지 못했어요. 다시 시도해 주세요.';
const returnError = '소셜 인증을 완료하지 못했어요. 다시 시도해 주세요.';

function readFlow() {
  try {
    const flow = JSON.parse(sessionStorage.getItem(flowKey));
    return Object.hasOwn(origins, flow?.provider) ? flow : null;
  } catch {
    return null;
  }
}

export function clearSocialFlow() {
  try { sessionStorage.removeItem(flowKey); } catch {}
}

export function readSocialResult() {
  const flow = readFlow();
  return loginResults.includes(flow?.status) ? flow : null;
}

export function requireSocialLink(result) {
  sessionStorage.setItem(flowKey, JSON.stringify({ ...result, status: 'LINK_REQUIRED' }));
}

export async function startSocialAuth(provider, userId) {
  if (!Object.hasOwn(origins, provider)) throw new Error(startError);
  const link = userId != null;
  const path = link ? `/guests/me/oauth/${provider}/link` : `/guests/oauth/${provider}/login`;
  const result = await api(path, { method: 'POST', body: {} });
  let url;
  try { url = new URL(result?.authorizationUrl); }
  catch { throw new Error(startError); }
  if (url.origin !== origins[provider] || url.username || url.password) throw new Error(startError);

  try { sessionStorage.setItem(flowKey, JSON.stringify({ provider, link, userId })); }
  catch { throw new Error(startError); }
  location.assign(url.href);
}

export async function completeSocialAuth(url) {
  const provider = /^\/auth\/social\/(google|kakao)\/?$/.exec(url.pathname)?.[1];
  const flow = readFlow();
  if (!flow || flow.provider !== provider || flow.status) throw new Error(returnError);

  if (flow.link) {
    const query = Object.fromEntries(['state', 'code', 'error'].map(key => [key, url.searchParams.get(key)]));
    if (!query.state || (!query.code && !query.error)) throw new Error(returnError);
    const result = await api(`/guests/me/oauth/${provider}/link/callback`, { query });
    if (result?.status === 'LOGGED_IN') {
      sessionStorage.setItem(flowKey, JSON.stringify({ provider, status: result.status }));
      return;
    }
    rememberSocialAccount(flow.userId);
    clearSocialFlow();
    return;
  }

  const status = url.searchParams.get('status');
  if (!loginResults.includes(status)) throw new Error(returnError);
  sessionStorage.setItem(flowKey, JSON.stringify({ provider, status }));
}

export function signupWithSocialAccount(provider, body) {
  return api(`/guests/oauth/${provider}/signup`, { method: 'POST', body });
}

export function rememberSocialAccount(userId) {
  if (userId == null) return;
  try { localStorage.setItem(accountKey, String(userId)); } catch {}
}

export function canLinkSocialAccount(guest) {
  if (guest?.userId == null) return false;
  if (Array.isArray(guest.linkedProviders)) return guest.linkedProviders.length === 0;
  try { return localStorage.getItem(accountKey) !== String(guest.userId); }
  catch { return true; }
}
