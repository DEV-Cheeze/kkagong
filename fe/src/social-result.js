import { initializeLanguage, setText } from './localization.js';
import { clearSocialFlow, completeSocialAuth } from './social-auth.js';

const url = new URL(location.href);
history.replaceState(null, '', url.pathname);
initializeLanguage();

const status = document.getElementById('social-result-status');
try {
  await completeSocialAuth(url);
  location.replace('/');
} catch (error) {
  clearSocialFlow();
  setText(status, error.message || '소셜 인증을 완료하지 못했어요. 다시 시도해 주세요.');
  document.getElementById('social-result-back').hidden = false;
}
