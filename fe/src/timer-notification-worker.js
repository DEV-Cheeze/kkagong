self.addEventListener('notificationclick', event => {
  event.notification.close();
  const app = new URL('./', self.location.href);
  event.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(clients => {
    const tab = clients.find(client => {
      const { origin, pathname } = new URL(client.url);
      return origin === app.origin && (pathname === app.pathname || pathname === app.pathname + 'index.html');
    });
    return tab ? tab.focus() : self.clients.openWindow(app.href);
  }));
});
