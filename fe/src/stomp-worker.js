import { createStompConnection } from './stomp-connection.js';

const receive = createStompConnection(event => self.postMessage(event));
self.addEventListener('message', ({ data }) => receive(data));
