import { createStompConnection } from './stomp-connection.js';

export function createStompClient() {
  const subscriptions = new Map();
  const listeners = new Set();
  let send;
  let connected = false;
  let enabled = false;
  let pagePaused = false;
  let sequence = 0;

  const isConnected = () => enabled && !pagePaused && connected;

  function receive(event) {
    if (event.type === 'connection') {
      if (event.connected && (!enabled || pagePaused)) return;
      connected = event.connected;
      for (const listen of listeners) listen(connected, connected ? undefined : event);
    } else if (isConnected()) subscriptions.get(event.id)?.receive(event.body, event.receivedAt);
  }

  function restoreSubscriptions() {
    for (const [id, { destination }] of subscriptions) send({ type: 'subscribe', id, destination });
  }

  function startConnection() {
    if (!send) {
      try {
        // The worker owns the socket so heartbeats don't depend on timers in a hidden tab.
        const worker = new Worker(new URL('./stomp-worker.js', import.meta.url), { type: 'module' });
        const post = message => worker.postMessage(message);
        worker.addEventListener('message', ({ data }) => { if (send === post) receive(data); });
        worker.addEventListener('error', () => {
          worker.terminate();
          send = createStompConnection(receive);
          if (connected) receive({ type: 'connection', connected: false, code: 1006 });
          restoreSubscriptions();
          if (enabled && !pagePaused) send({ type: 'start' });
        }, { once: true });
        send = post;
      } catch {
        send = createStompConnection(receive);
      }
      restoreSubscriptions();
    }
    send({ type: 'start' });
  }

  function wake() {
    if (enabled && !pagePaused) send?.({ type: 'wake' });
  }

  window.addEventListener('pagehide', () => {
    pagePaused = true;
    send?.({ type: 'stop' });
  });
  window.addEventListener('pageshow', () => {
    if (!pagePaused) return;
    pagePaused = false;
    if (enabled) startConnection();
  });
  window.addEventListener('online', wake);
  document.addEventListener('resume', wake);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) wake(); });

  return {
    start() {
      enabled = true;
      if (!pagePaused) startConnection();
    },
    stop() {
      enabled = false;
      send?.({ type: 'stop' });
    },
    get connected() { return isConnected(); },
    onConnection(listen) { listeners.add(listen); },
    subscribe(destination, receive) {
      const id = String(++sequence);
      subscriptions.set(id, { destination, receive });
      send?.({ type: 'subscribe', id, destination });
      return () => {
        subscriptions.delete(id);
        send?.({ type: 'unsubscribe', id });
      };
    },
    publish(destination) {
      if (!isConnected()) return false;
      send({ type: 'publish', destination });
      return true;
    }
  };
}
