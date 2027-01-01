export const styleChoices = {
  hair: [['original', '기본'], ['espresso', '흑갈색'], ['chestnut', '밤색'], ['honey', '밀크티색']],
  top: [['original', '기본'], ['rose', '말린 장미'], ['sky', '하늘색'], ['oat', '귀리색']],
  face: [['original', '기본'], ['smile', '미소'], ['blush', '볼터치']],
  cup: [
    ['mug', '크림 머그잔'], ['americano', '아이스 아메리카노'], ['latte', '핫 카페라떼'],
    ['tumbler', '세이지 텀블러'], ['iced', '아이스 라테'], ['none', '없음']
  ],
  prop: [['none', '없음'], ['laptop', '노트북'], ['tablet', '패드'], ['workbook', '문제집'], ['notebook', '공책'],
    ['legal-pad', '절취 노트'], ['hardcover-book', '무지 책']],
  propColor: [['black', '블랙'], ['white', '화이트'], ['silver', '실버'], ['gold', '골드'], ['rose-gold', '로즈골드'],
    ['red', '빨강'], ['yellow', '노랑'], ['green', '초록'], ['blue', '파랑']]
};

const sharedProps = {
  laptop: { black: 'LAPTOP_BLACK', white: 'LAPTOP_WHITE', silver: 'LAPTOP_SILVER', gold: 'LAPTOP_GOLD' },
  tablet: { black: 'TABLET_BLACK', white: 'TABLET_WHITE', silver: 'TABLET_SILVER', 'rose-gold': 'TABLET_ROSE_GOLD' },
  workbook: { black: 'WORKBOOK' },
  notebook: { black: 'NOTEBOOK' },
  'legal-pad': { black: 'LEGAL_PAD' },
  'hardcover-book': { red: 'BOOK_RED', yellow: 'BOOK_YELLOW', green: 'BOOK_GREEN', blue: 'BOOK_BLUE' }
};

export function hasPropColors(prop) {
  return Object.hasOwn(sharedProps, prop) && Object.keys(sharedProps[prop]).length > 1;
}

export function propColorFor(prop, color) {
  if (!Object.hasOwn(sharedProps, prop)) return 'black';
  const colors = sharedProps[prop];
  return Object.hasOwn(colors, color) ? color : Object.keys(colors)[0];
}

export function sharedTableProp(prop, color) {
  return Object.hasOwn(sharedProps, prop) ? sharedProps[prop][propColorFor(prop, color)] : 'NONE';
}

export function readSharedTableProp(value) {
  for (const [prop, colors] of Object.entries(sharedProps)) {
    for (const [propColor, code] of Object.entries(colors)) {
      if (code === value) return { prop, propColor };
    }
  }
  return { prop: 'none', propColor: 'black' };
}

export function readPersonalStyle(value) {
  if (value?.prop === 'laptop-black' || value?.prop === 'laptop-white') {
    value = { ...value, prop: 'laptop', propColor: value.prop === 'laptop-white' ? 'white' : 'black' };
  }
  const style = Object.fromEntries(Object.entries(styleChoices).map(([key, choices]) => {
    const saved = value?.[key];
    return [key, choices.some(([id]) => id === saved) ? saved : choices[0][0]];
  }));
  if (style.prop !== 'none') style.propColor = propColorFor(style.prop, style.propColor);
  return style;
}
