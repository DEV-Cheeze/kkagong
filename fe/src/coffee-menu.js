export const coffees = {
  americano: {
    name: '아메리카노',
    english: 'Americano',
    letteringWidth: 66,
    defaultTemperature: 'ice',
    hot: {
      id: 'hot-americano',
      label: '핫 아메리카노',
      description: '진하게 내린 에스프레소에 따뜻한 물을 더했어요.',
      illustration: 'menu-hot-americano.webp',
      alt: '아이보리 잔에 담긴 따뜻한 아메리카노'
    },
    ice: {
      id: 'americano',
      label: '아이스 아메리카노',
      description: '진하게 내린 에스프레소에 차가운 물과 얼음을 더했어요.',
      illustration: 'menu-iced-americano.webp',
      alt: '투명한 유리잔에 담긴 아메리카노와 얼음'
    }
  },
  latte: {
    name: '카페라떼',
    english: 'Café Latte',
    letteringWidth: 56,
    defaultTemperature: 'hot',
    hot: {
      id: 'latte',
      label: '핫 카페라떼',
      description: '에스프레소에 데운 우유와 고운 거품을 얹은 부드러운 커피예요.',
      illustration: 'menu-hot-latte.webp',
      alt: '아이보리 잔에 담긴 카페라떼와 라테 아트'
    },
    ice: {
      id: 'iced-latte',
      label: '아이스 카페라떼',
      description: '차가운 우유와 얼음 위로 에스프레소를 부어 고소하고 시원해요.',
      illustration: 'menu-iced-latte.webp',
      alt: '우유에 에스프레소가 부드럽게 섞인 아이스 카페라떼'
    }
  },
  lemonade: {
    name: '레모네이드',
    english: 'Lemonade',
    letteringWidth: 76,
    defaultTemperature: 'ice',
    ice: {
      id: 'lemonade',
      label: '아이스 레모네이드',
      description: '레몬의 새콤한 맛을 담은 시원한 음료예요.',
      illustration: 'menu-iced-lemonade.webp',
      alt: '얼음과 레몬 조각이 담긴 투명한 레모네이드 잔'
    }
  },
  matcha: {
    name: '말차라떼',
    english: 'Matcha Latte',
    letteringWidth: 70,
    defaultTemperature: 'hot',
    hot: {
      id: 'matcha-latte',
      label: '핫 말차라떼',
      description: '쌉싸름한 말차에 따뜻한 우유와 고운 거품을 더했어요.',
      illustration: 'menu-hot-matcha.webp',
      alt: '아이보리 잔에 담긴 초록빛 말차라떼'
    },
    ice: {
      id: 'iced-matcha-latte',
      label: '아이스 말차라떼',
      description: '말차와 차가운 우유를 섞어 부드럽고 시원해요.',
      illustration: 'menu-iced-matcha.webp',
      alt: '얼음 아래로 말차와 우유가 섞인 유리잔'
    }
  },
  chocolate: {
    name: '초코라떼',
    english: 'Chocolate Latte',
    letteringWidth: 78,
    defaultTemperature: 'hot',
    hot: {
      id: 'chocolate-latte',
      label: '핫 초코라떼',
      description: '진한 초콜릿을 따뜻한 우유에 녹인 달콤한 음료예요.',
      illustration: 'menu-hot-chocolate.webp',
      alt: '아이보리 잔에 담긴 따뜻한 초코라떼'
    },
    ice: {
      id: 'iced-chocolate-latte',
      label: '아이스 초코라떼',
      description: '우유에 진한 초콜릿을 섞고 얼음을 더했어요.',
      illustration: 'menu-iced-chocolate.webp',
      alt: '얼음이 든 코코아빛 초코라떼 유리잔'
    }
  }
};

const variants = Object.entries(coffees).flatMap(([coffee, item]) =>
  ['hot', 'ice'].filter(temperature => item[temperature])
    .map(temperature => ({ ...item[temperature], coffee, temperature }))
);
const variantsById = new Map(variants.map(item => [item.id, item]));

export const coffeeMenu = Object.fromEntries(variants.map(({ id, label }) => [id, label]));

export function validCoffee(value) {
  return variantsById.has(value) ? value : '';
}

export function coffeeDetails(value) {
  return variantsById.get(value);
}
