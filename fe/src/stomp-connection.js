import { apiOrigin } from './api-origin.js';

const heartbeatMs = 20_000;
const handshakeMs = 10_000;

// Spring sends UTF-8 JSON frames followed by a NUL, with separate LF heartbeats.
export function createStompConnection(emit) {
  const url = new URL('/ws-stomp', apiOrigin ?? location.origin);
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
  const subscriptions = new Map();
  let socket;
  let connected = false;
  let enabled = false;
  let retry;
  let retryMs = 1000;
  let retryOnClose = false;
  let openedAt;
  let lastReceived;
  let receiveTimeout = 0;

  function send(command, headers = {}) {
    if (socket?.readyState !== WebSocket.OPEN) return;
    const lines = Object.entries(headers).map(([key, value]) => key + ':' + value);
    socket.send([command, ...lines, '', '\0'].join('\n'));
  }

  function open() {
    if (!enabled || socket || retry) return;
    const connection = new WebSocket(url, ['v12.stomp']);
    socket = connection;
    openedAt = lastReceived = Date.now();
    receiveTimeout = 0;
    let buffer = '';
    let sender;
    let monitor;
    const timeout = setTimeout(() => connection.close(), handshakeMs);

    connection.addEventListener('open', () => {
      if (socket === connection && enabled) send('CONNECT', {
        'accept-version': '1.2', host: url.host, 'heart-beat': `${heartbeatMs},${heartbeatMs}`
      });
    });
    connection.addEventListener('message', ({ data }) => {
      if (socket !== connection || connection.readyState !== WebSocket.OPEN || !enabled || typeof data !== 'string') return;
      lastReceived = Date.now();
      buffer = (buffer + data).replace(/^[\r\n]+/, '');
      let end;
      while ((end = buffer.indexOf('\0')) >= 0) {
        const frame = buffer.slice(0, end);
        buffer = buffer.slice(end + 1).replace(/^[\r\n]+/, '');
        const separator = /\r?\n\r?\n/.exec(frame);
        if (!separator) continue;
        const [command, ...lines] = frame.slice(0, separator.index).split(/\r?\n/);
        const headers = new Map(lines.map(line => [line.slice(0, line.indexOf(':')), line.slice(line.indexOf(':') + 1)]));
        if (command === 'CONNECTED' && !connected) {
          clearTimeout(timeout);
          connected = true;
          retryMs = 1000;
          const [serverSend, serverReceive] = (headers.get('heart-beat') ?? '0,0').split(',').map(Number);
          if (serverReceive > 0) sender = setInterval(() => {
            if (connection.readyState === WebSocket.OPEN) connection.send('\n');
          }, Math.max(heartbeatMs, serverReceive));
          if (serverSend > 0) {
            const period = Math.max(heartbeatMs, serverSend);
            receiveTimeout = period * 3;
            monitor = setInterval(() => {
              if (Date.now() - lastReceived > receiveTimeout) connection.close(4000, 'Heartbeat timeout');
            }, period);
          }
          for (const [id, destination] of subscriptions) send('SUBSCRIBE', { id, destination });
          emit({ type: 'connection', connected: true });
        } else if (command === 'MESSAGE') {
          let body;
          try { body = JSON.parse(frame.slice(separator.index + separator[0].length)); } catch { continue; }
          emit({ type: 'message', id: headers.get('subscription'), body, receivedAt: lastReceived });
        } else if (command === 'ERROR') {
          connection.close();
        }
      }
    });
    connection.addEventListener('close', ({ code, reason, wasClean }) => {
      clearTimeout(timeout);
      clearInterval(sender);
      clearInterval(monitor);
      socket = null;
      connected = false;
      const retryImmediately = retryOnClose;
      retryOnClose = false;
      emit({ type: 'connection', connected: false, code, reason, wasClean });
      if (!enabled || socket || retry) return;
      if (retryImmediately) open();
      else {
        retry = setTimeout(() => {
          retry = null;
          open();
        }, retryMs);
        retryMs = Math.min(16_000, retryMs * 2);
      }
    });
  }

  function clearRetry() {
    clearTimeout(retry);
    retry = null;
  }

  function wake() {
    if (!enabled) return;
    clearRetry();
    if (!socket) open();
    else if (socket.readyState >= WebSocket.CLOSING) retryOnClose = true;
    else if (connected ? receiveTimeout && Date.now() - lastReceived > receiveTimeout : Date.now() - openedAt >= handshakeMs) {
      retryOnClose = true;
      socket.close(4000, connected ? 'Heartbeat timeout' : 'Handshake timeout');
    }
  }

  return ({ type, id, destination }) => {
    switch (type) {
      case 'start':
        enabled = true;
        wake();
        break;
      case 'stop':
        enabled = false;
        clearRetry();
        socket?.close();
        break;
      case 'wake':
        wake();
        break;
      case 'subscribe':
        subscriptions.set(id, destination);
        if (connected) send('SUBSCRIBE', { id, destination });
        break;
      case 'unsubscribe':
        subscriptions.delete(id);
        if (connected) send('UNSUBSCRIBE', { id });
        break;
      case 'publish':
        if (connected) send('SEND', { destination });
        break;
    }
  };
}
