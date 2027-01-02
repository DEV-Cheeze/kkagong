import { getLanguage, onLanguageChange, setAttribute, setText, t } from './localization.js';
import { coffees, coffeeDetails } from './coffee-menu.js';

export function readNickname(value) {
  return typeof value === 'string' ? value.trim().slice(0, 16) : '';
}

export function attachVisit({ getProfile, canChooseEntry, onSocialLogin, onChooseGuest, onProfile, onCoffeeChoice = () => {}, onOrder, onSolo, onOpen }) {
  const get = id => document.getElementById(id);
  const dialog = get('visit-dialog');
  const start = get('visit-start');
  const socialButtons = [...start.querySelectorAll('[data-social-login]')];
  const startGuest = get('visit-as-guest');
  const profile = get('visit-profile');
  const nickname = get('nickname');
  const profileBack = get('profile-back');
  const profileNext = get('profile-next');
  const profileSolo = get('profile-solo');
  const menu = get('visit-menu');
  const menuBack = get('menu-back');
  const menuOrder = get('menu-order');
  const avatars = [...profile.querySelectorAll('[data-avatar]')];
  const closeButtons = [...dialog.querySelectorAll('.visit-close')];
  const menuList = menu.querySelector('.coffee-menu-list');
  const drinkInputs = Object.entries(coffees).map(([id, drink]) => {
    const item = document.createElement('label');
    item.className = 'coffee-menu-item';
    const input = document.createElement('input');
    input.type = 'radio';
    input.name = 'drink';
    input.value = id;
    const lettering = new Image(drink.letteringWidth, 31);
    lettering.className = 'coffee-menu-lettering';
    lettering.alt = menuName(drink);
    lettering.src = './assets/menu-' + id + '-lettering.png';
    item.append(input, lettering);
    menuList.append(item);
    return input;
  });
  const temperatureInputs = [...menu.querySelectorAll('input[name="temperature"]')];
  const illustration = get('menu-illustration');
  const drinkName = get('menu-drink-name');
  const drinkTemperature = get('menu-drink-temperature');
  const description = get('menu-description');
  const titles = { start: 'start-title', profile: 'profile-title', menu: 'menu-title' };
  const pages = { start, profile, menu };
  const errors = Object.fromEntries(Object.keys(pages).map(step => [step, get(`visit-${step}-error`)]));
  let editing = false;
  let avatar = 'woman';
  let coffee = 'americano';
  let preferredTemperature;
  let temperature;
  let saving = false;

  function menuName(drink) {
    return getLanguage() === 'en' ? drink.english : drink.name + ' ' + drink.english;
  }

  function updateMenu() {
    const drink = coffees[coffee];
    temperature = drink[preferredTemperature] ? preferredTemperature : drink.defaultTemperature;
    for (const input of drinkInputs) input.checked = input.value === coffee;
    for (const input of temperatureInputs) {
      input.disabled = !drink[input.value];
      input.labels[0].hidden = input.disabled;
      input.checked = input.value === temperature;
    }
    const choice = drink[temperature];
    const lettering = drinkInputs.find(input => input.checked).labels[0].querySelector('.coffee-menu-lettering');
    illustration.src = './assets/' + choice.illustration;
    setAttribute(illustration, 'alt', choice.alt);
    drinkName.replaceChildren(lettering.cloneNode());
    drinkTemperature.src = './assets/menu-' + temperature + '-lettering.png';
    drinkTemperature.alt = temperature.toUpperCase();
    setText(description, choice.description);
    if (dialog.open && dialog.dataset.step === 'menu' && !saving) onCoffeeChoice(choice.id);
  }

  function selectAvatar(variant) {
    avatar = variant;
    for (const button of avatars) button.setAttribute('aria-pressed', String(button.dataset.avatar === avatar));
  }

  function show(step) {
    for (const [name, page] of Object.entries(pages)) page.hidden = name !== step;
    dialog.dataset.step = step;
    dialog.setAttribute('aria-labelledby', titles[step]);
    profileBack.hidden = editing || !canChooseEntry();
    profileSolo.hidden = editing;
    menuBack.hidden = editing;
    setText(profileNext, editing ? '저장' : '음료 고르기');
    for (const close of closeButtons) close.hidden = !editing;
    for (const error of Object.values(errors)) error.hidden = true;
    if (dialog.open) focusStep(step);
  }

  function focusStep(step) {
    if (step === 'start') socialButtons[0].focus({ preventScroll: true });
    if (step === 'profile') avatars.find(button => button.dataset.avatar === avatar).focus({ preventScroll: true });
    if (step === 'menu') {
      drinkInputs.find(input => input.checked).focus({ preventScroll: true });
      onCoffeeChoice(coffees[coffee][temperature].id);
    }
  }

  function open(step, edit = false, message) {
    if (dialog.open) return;
    const saved = getProfile();
    editing = edit;
    selectAvatar(saved.avatar);
    nickname.value = saved.nickname || (editing ? '' : '까공이');
    nickname.setCustomValidity('');
    const ordered = coffeeDetails(saved.order);
    coffee = ordered?.coffee ?? 'americano';
    preferredTemperature = ordered?.temperature;
    updateMenu();
    show(step);
    if (message) showError(step, message);
    onOpen();
    dialog.showModal();
    focusStep(step);
  }

  for (const button of socialButtons) button.addEventListener('click', async () => {
    const started = await save('start', [...socialButtons, startGuest], () => onSocialLogin(button.dataset.socialLogin));
    if (!started) button.focus({ preventScroll: true });
  });
  startGuest.addEventListener('click', () => { onChooseGuest(); show('profile'); });
  profileBack.addEventListener('click', () => { onChooseGuest(); show('start'); });
  for (const button of avatars) button.addEventListener('click', () => selectAvatar(button.dataset.avatar));
  for (const input of drinkInputs) input.addEventListener('change', () => {
    coffee = input.value;
    updateMenu();
  });
  for (const input of temperatureInputs) {
    input.addEventListener('click', () => { preferredTemperature = input.value; });
    input.addEventListener('change', () => {
      preferredTemperature = input.value;
      updateMenu();
    });
  }
  for (const button of closeButtons) button.addEventListener('click', () => dialog.close());
  menuBack.addEventListener('click', () => show('profile'));
  nickname.addEventListener('input', () => nickname.setCustomValidity(''));

  function showError(step, message) {
    setText(errors[step], message);
    errors[step].hidden = false;
  }

  async function save(step, fields, action) {
    if (saving) return false;
    saving = true;
    errors[step].hidden = true;
    const controls = [...fields, ...closeButtons];
    for (const button of controls) button.disabled = true;
    try {
      await action();
      return true;
    } catch (error) {
      showError(step, error.message || '저장하지 못했어요. 다시 시도해 주세요.');
      return false;
    } finally {
      saving = false;
      for (const button of controls) button.disabled = false;
    }
  }

  profile.addEventListener('submit', async event => {
    event.preventDefault();
    const name = readNickname(nickname.value);
    if (!name) {
      nickname.setCustomValidity(t('닉네임을 입력해 주세요.'));
      nickname.reportValidity();
      return;
    }
    const solo = event.submitter === profileSolo;
    if (!await save('profile', [profileBack, profileNext, profileSolo, nickname, ...avatars], () => onProfile({ avatar, nickname: name }))) return;
    if (editing) dialog.close();
    else if (solo) {
      dialog.close();
      onSolo();
    } else show('menu');
  });

  menu.addEventListener('submit', async event => {
    event.preventDefault();
    if (!await save('menu', [menuBack, menuOrder], () => onOrder(coffees[coffee][temperature].id))) return;
    dialog.close();
  });

  dialog.addEventListener('cancel', event => {
    if (!editing || saving) event.preventDefault();
  });

  onLanguageChange(() => {
    if (nickname.validity.customError) nickname.setCustomValidity(t('닉네임을 입력해 주세요.'));
    for (const input of drinkInputs) input.labels[0].querySelector('.coffee-menu-lettering').alt = menuName(coffees[input.value]);
    const lettering = drinkName.querySelector('.coffee-menu-lettering');
    if (lettering) lettering.alt = menuName(coffees[coffee]);
  });

  return {
    begin(step = 'profile', message) { open(step, false, message); },
    editProfile() { open('profile', true); },
    orderAgain() { open('menu', true); }
  };
}
