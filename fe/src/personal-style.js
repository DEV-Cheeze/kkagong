export const styleChoices = {
  hair: [['original', '기본'], ['espresso', '흑갈색'], ['chestnut', '밤색'], ['honey', '밀크티색']],
  top: [['original', '기본'], ['rose', '말린 장미'], ['sky', '하늘색'], ['oat', '귀리색']],
  face: [['original', '기본'], ['smile', '미소'], ['blush', '볼터치']],
  cup: [
    ['mug', '크림 머그잔'], ['americano', '아이스 아메리카노'], ['latte', '핫 카페라떼'],
    ['tumbler', '세이지 텀블러'], ['iced', '아이스 라테'], ['none', '없음']
  ],
  prop: [['none', '없음'], ['notebook', '노트와 펜'], ['cake', '조각 케이크'], ['flowers', '작은 꽃병']]
};

export function readPersonalStyle(value) {
  return Object.fromEntries(Object.entries(styleChoices).map(([key, choices]) => {
    const saved = value?.[key];
    return [key, choices.some(([id]) => id === saved) ? saved : choices[0][0]];
  }));
}
