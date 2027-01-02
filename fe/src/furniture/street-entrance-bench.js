import { box, groupAt, rod } from '../scene-mesh.js';

export function entranceBench(parent, x, z, yaw) {
  const seat = groupAt(parent, x, .122, z, yaw);
  for (const leg of [-.58,.58]) {
    rod(seat,'#66584c',[leg,.015,-.16],[leg,.43,-.13],.033,5,false);
    rod(seat,'#66584c',[leg,.015,.18],[leg,.83,.23],.035,5,false);
  }
  for (let board=0;board<4;board++) box(seat, board%2 ? '#be8857' : '#d2a26d', 0, .423, -.15+board*.094, 1.39, .060, .086, false);
  for (let board=0;board<3;board++) box(seat, board%2 ? '#ba8558' : '#cc9b68', 0, .549+board*.091, .183+board*.021, 1.39, .079, .039, false);
}
