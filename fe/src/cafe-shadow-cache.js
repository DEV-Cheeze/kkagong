// The production and development builds stamp this value after copying src.
const shadowBuild = '';

export async function openCafeShadowCache() {
  if (!shadowBuild || !globalThis.indexedDB) return null;
  try {
    const database = await new Promise((resolve, reject) => {
      const request = indexedDB.open('kkagong-cafe-static-shadows', 1);
      request.onupgradeneeded = () => request.result.createObjectStore('bakes');
      request.onerror = () => reject(request.error);
      request.onsuccess = () => resolve(request.result);
    });
    const store = mode => database.transaction('bakes', mode).objectStore('bakes');
    return {
      async read() {
        const entry = await new Promise((resolve, reject) => {
          const request = store('readonly').get('cafe');
          request.onsuccess = () => resolve(request.result);
          request.onerror = () => reject(request.error);
        });
        return entry?.build === shadowBuild ? entry.shadows : null;
      },
      write(shadows) { store('readwrite').put({ build: shadowBuild, shadows }, 'cafe'); },
      close() { database.close(); }
    };
  } catch {
    return null;
  }
}
