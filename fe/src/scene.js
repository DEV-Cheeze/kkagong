import { loadDessertLabelFont } from './furniture/desserts/display-dish.js';
import { cafeRoomInterior } from './cafe-room-shadows.js';
import { t } from './localization.js';
import * as THREE from './vendor/three.module.min.js';
import { canvasTexture, createCafeMap, defaultSeatId, groupAt, plane, storefrontOpenings } from './cafe-map.js';
import { WebGLPixelRenderer } from './webgl-pixel-renderer.js';
import { counterReflectionLayer } from './counter-mirror.js';
import { cafeAtmosphere, homeLight, makeAtmosphere, seoulClock, seoulSolarDay } from './atmosphere.js';
import { createStreet, createWindowFlash } from './street.js';
import { streetReflectionLayer } from './street-reflection.js';
import { cafeFlashStrength, cafeLampAppearance, cafeLampFade, cafeStorefrontShell, ceilingLamps, defaultCafeLampAppearance, defaultLampAppearance, lampAppearance, pendantSpreadScale, room } from './cafe-lighting.js';
import { createAvatarFrames } from './avatar-art.js';
import { collectDisplayEmitter, lightAvatarFromDisplays } from './props/display-light.js';
import { createCheerNote, findCheerNoteSpot } from './props/cheer-note-stack.js';
import { createTableDrinkPool, createTableSetting, tabletopOccupiedSpace } from './seat-props.js';
import { createCafeBarista } from './cafe-barista.js';
import { laptopLayout } from './props/laptop-layout.js';
import { fullCupMs, remainingCoffee } from './coffee-state.js';
import { coffeeMenu, validCoffee } from './coffee-menu.js';
import { createMyRoom } from './my-room.js';
import { riverFrameMs } from './river-view.js';
import { cafeSunFeather, projectWindowLight } from './window-sunlight.js';
import { createCloudField } from './sky-clouds.js';
import { createTabletopShadows } from './tabletop-shadows.js';

const TAU = Math.PI * 2;
const PIXEL_SCALE = 2;
const MIN_ZOOM = .67;
const MAX_ZOOM = 2.75;
const HOME_YAW = .69;
const HOME_ELEVATION = .615;
const ROOM_ANIMATION_MS = 42;
const DRINK_TURN_MS = 1120;
const BARISTA_RESUME_DELAY_MS = 180;
const indoorNight = new THREE.Color('#0c111b');
const indoorDay = new THREE.Color('#dfd2b9');
const ASSETS = './assets/';
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)').matches;
const windowReceiverPadding = .005;
const cafeSunWindow = {
  facing: 1, z: room.frontZ,
  feather: cafeSunFeather,
  min: [cafeRoomInterior.x[0] - windowReceiverPadding, .001, room.backZ + .075],
  max: [cafeRoomInterior.x[1] + windowReceiverPadding, room.height, room.frontZ - .135],
  panes: storefrontOpenings.map(pane => ({
    ...pane, left: pane.left * room.widthScale, right: pane.right * room.widthScale, z: room.frontZ + pane.z
  })),
  blockers: [cafeStorefrontShell.upperWall, cafeStorefrontShell.canopy].map(({ center: [x, y, z], size: [w, h, d] }) => ({
    center: [-x * room.widthScale, y, room.frontZ + cafeStorefrontShell.offset - z],
    halfSize: [w * room.widthScale / 2, h / 2, d / 2]
  }))
};
const storefrontViewBounds = new THREE.Box3(
  new THREE.Vector3(-room.halfWidth * room.widthScale - .25, -.25, room.frontZ - .25),
  new THREE.Vector3(room.halfWidth * room.widthScale + .25, room.height + .25, room.frontZ + .25)
);

function cafeTablePitch(seat, heightOffset) {
  const { laptop, drink = seat.tabletop } = laptopLayout(seat);
  const x = THREE.MathUtils.lerp(laptop.x, drink.x, .35) - seat.x;
  const z = THREE.MathUtils.lerp(laptop.z, drink.z, .35) - seat.z;
  const distance = x * Math.sin(seat.heading) + z * Math.cos(seat.heading);
  const eyeY = seat.height + .85 + heightOffset;
  return Math.atan2(seat.tabletop.y + .10 - eyeY, distance);
}

function loadImage(path) {
  return new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => resolve(image);
    image.onerror = () => reject(new Error('Could not load ' + path));
    image.src = ASSETS + path;
  });
}

function buildCharacter(scene) {
  const sprite = new THREE.Mesh(
    new THREE.PlaneGeometry(1.62, 1.62),
    new THREE.MeshBasicMaterial({ color: '#ffffff', alphaTest: .5, side: THREE.DoubleSide, toneMapped: false })
  );
  sprite.material.userData.displayLight = { value: new THREE.Vector4() };
  sprite.rotation.order = 'YXZ';
  scene.add(sprite);
  return sprite;
}

function seatPicks(seats, widthScale) {
  const chairBounds = new THREE.BoxGeometry(.73 * widthScale, 1.10, .73);
  const benchBounds = seats.some(seat => seat.kind === 'bench') ? new THREE.BoxGeometry(.72 * widthScale, .51, .70) : null;
  const material = new THREE.MeshBasicMaterial();
  return seats.map(seat => {
    const bench = seat.kind === 'bench';
    const mesh = new THREE.Mesh(bench ? benchBounds : chairBounds, material);
    mesh.position.set(seat.x, bench ? .41 : .57, seat.z);
    mesh.updateMatrixWorld(true);
    mesh.userData.seat = seat;
    return mesh;
  });
}

function lensGlowTexture(pendant = false, tone = 0) {
  const size = 64;
  const warmth = pendant ? 1 - tone : 0;
  return canvasTexture(size, size, ctx => {
    const pixels = ctx.createImageData(size, size);
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
      const radius = Math.hypot(x + .5 - size / 2, y + .5 - size / 2) / (size / 2);
      const edge = 1 - THREE.MathUtils.smoothstep(radius, .0, 1);
      const alpha = Math.exp(-(pendant ? 4.8 : 7) * radius * radius) * edge;
      const fringe = THREE.MathUtils.smoothstep(radius, .06, .52);
      const green = Math.round(255 - warmth * (6 + 86 * fringe));
      const blue = Math.round(255 - warmth * (21 + 136 * fringe));
      pixels.data.set([255, green, blue, Math.round(255 * alpha)], (y * size + x) * 4);
    }
    ctx.putImageData(pixels, 0, 0);
  });
}

function buildLensGlows(scene) {
  const group = groupAt(scene);
  group.name = 'cafe-lens-glows';
  let active = defaultCafeLampAppearance;
  const whiteGlow = new THREE.Color('#ffffff');
  const trackTexture = lensGlowTexture();
  const materials = [];
  function addGlow(position, size, circuit, direction) {
    position.x *= room.widthScale;
    const material = materials[circuit] ??= new THREE.MeshBasicMaterial({
      map: direction ? trackTexture : lensGlowTexture(true, active.groups[circuit].tone),
      color: direction ? new THREE.Color().setRGB(...active.groups[circuit].color, THREE.SRGBColorSpace) : whiteGlow,
      transparent: true, depthWrite: false, toneMapped: Boolean(direction)
    });
    const width = direction ? size : size * pendantSpreadScale;
    const glow = plane(group, material, position.x, position.y, position.z, width, width);
    glow.scale.setScalar(active.groups[circuit].glowScale);
    glow.renderOrder = 16;
    return { glow, direction, circuit };
  }
  const spots = ceilingLamps.flatMap(({ pendant, source, direction, power, group: circuit }) => {
    if (pendant === 'drop') {
      const [x, y, z] = source;
      return [addGlow(new THREE.Vector3(x, y + .046, z), .47, circuit), addGlow(new THREE.Vector3(x, y - .10, z), .30, circuit)];
    }
    const position = new THREE.Vector3(...source);
    if (pendant) return [addGlow(position, .45, circuit)];
    const axis = new THREE.Vector3(...direction);
    position.addScaledVector(axis, .051);
    axis.x *= room.widthScale;
    return [addGlow(position, power > .65 ? .44 : .36, circuit, axis.normalize())];
  });
  const view = new THREE.Vector3();
  group.visible = false;
  return {
    setLampAppearance(appearance) {
      for (const [i, material] of materials.entries()) {
        const { tone, color } = appearance.groups[i];
        if (material.map === trackTexture) material.color.setRGB(...color, THREE.SRGBColorSpace);
        else if (tone !== active.groups[i].tone) {
          material.map.dispose();
          material.map = lensGlowTexture(true, tone);
        }
      }
      for (const { glow, circuit } of spots) glow.scale.setScalar(appearance.groups[circuit].glowScale);
      active = appearance;
    },
    update(camera, daylightStrength) {
      group.visible = !!camera && active.peak > 0;
      if (!group.visible) return;
      for (const [i, material] of materials.entries()) {
        material.opacity = Math.min(1, (.86 + (1 - daylightStrength) * .13) * Math.sqrt(active.groups[i].glowStrength));
      }
      for (const { glow, direction, circuit } of spots) {
        view.subVectors(camera.position, glow.position);
        glow.visible = active.groups[circuit].glowStrength > 0 && (!direction || view.dot(direction) > .09);
        if (glow.visible) glow.quaternion.copy(camera.quaternion);
      }
    }
  };
}

function lighting(scene) {
  const hemisphere = new THREE.HemisphereLight('#fff8e8', '#b2a48d', 1.74);
  const ambient = new THREE.AmbientLight('#fff8ee', .43);
  const sun = new THREE.DirectionalLight('#fff2d8', 1.52);
  sun.position.set(...homeLight.sun);
  sun.castShadow = true;
  sun.shadow.mapSize.set(1024, 1024);
  Object.assign(sun.shadow.camera, { left: -9.7, right: 9.7, top: 9.7, bottom: -9.7, near: 1.0, far: 30 });
  sun.shadow.intensity = homeLight.shadow;
  sun.shadow.bias = -.00037;
  sun.shadow.normalBias = .023;
  for (const light of [hemisphere, ambient, sun]) {
    light.layers.enable(counterReflectionLayer);
    light.layers.enable(streetReflectionLayer);
  }
  scene.add(hemisphere, ambient, sun);
  return { hemisphere, ambient, sun };
}

function myRoomLight(outside, opening, lamp) {
  const daylight = opening * outside.interiorDaylight;
  const electric = .39 * (1 - Math.exp(-1.15 * lamp.strength));
  const ambient = .026 + .56 * daylight + electric;
  const warmth = electric / ambient * (1 - lamp.tone);
  const surfaceTint = [1 + warmth * .092, 1 - warmth * .025, 1 - warmth * .19];
  // Light the room's surfaces while keeping the laptop and other emissive materials at full exposure.
  return {
    ...homeLight, sun: [3.9, 6.1, -9.3], sunColor: outside.sunColor, surfaceTint,
    direct: .86 * daylight * (.40 + .60 * outside.direct), ambient
  };
}

function roomBounds(root) {
  root.updateWorldMatrix(true, true);
  const entries = [];
  root.traverse(mesh => {
    if (!mesh.isMesh) return;
    if (!mesh.geometry.boundingBox) mesh.geometry.computeBoundingBox();
    const bounds = mesh.geometry.boundingBox.clone().applyMatrix4(mesh.matrixWorld);
    if (bounds.isEmpty()) return;
    const parents = [];
    for (let node = mesh; node; node = node === root ? null : node.parent) parents.push(node);
    entries.push({ bounds, parents });
  });
  return entries;
}

function highestPoint(entries, camera) {
  const [, x, , , , y, , , , z, , , , offset] = camera.matrixWorldInverse.elements;
  let top = -Infinity;
  for (const { bounds: { min, max }, parents } of entries) {
    if (parents.some(node => !node.visible)) continue;
    top = Math.max(top, x * (x < 0 ? min.x : max.x) + y * (y < 0 ? min.y : max.y) + z * (z < 0 ? min.z : max.z) + offset);
  }
  return top;
}

export async function createScene(options) {
  const avatars = Promise.all([
    loadImage('sweetsants-woman-sprites.png'), loadImage('sweetsants-man-sprites.png'),
    loadImage('sweetsants-barista-sprites.png')
  ]);
  const dessertLabels = loadDessertLabelFont();
  const world = new THREE.Scene();
  const lights = lighting(world);
  const cafe = groupAt(world);
  const [renderer, [woman, man, barista], map] = await Promise.all([
    WebGLPixelRenderer.create(options.canvas) ?? import('./software-renderer.js').then(({ SoftwareRenderer }) => new SoftwareRenderer(options.canvas)),
    avatars,
    dessertLabels.then(() => createCafeMap(cafe))
  ]);
  return new CafeScene(options, { woman: createAvatarFrames(woman), man: createAvatarFrames(man) },
    renderer, barista, { world, lights, cafe, map });
}

class CafeScene {
  constructor({
    canvas, viewport, onSeat, canSelectSeat = () => true, onSeatMarker = () => {},
    onGuest = () => {}, onZoom, onMarker, onVisitors = () => {},
    menuBoardButton, onMenuBoard = () => {}, onOrderMenu = () => {}, onBaristaSpeech = () => {}, canBaristaRespond = () => true,
    onSpaceGap = () => {}, onBlind = () => {}, spaceHeadroom = () => 70, seated = true,
    tableProp = 'none', tablePropColor = 'black', onTablePropBlocked = () => {},
    onTablePropChange = () => {}, onCheerNote = () => {}, onCheerNoteHover = () => {}
  }, frames, renderer, baristaSheet, { world, lights, cafe, map }) {
    this.canvas = canvas;
    this.viewport = viewport;
    this.onSeat = onSeat;
    this.canSelectSeat = canSelectSeat;
    this.onSeatMarker = onSeatMarker;
    this.onGuest = onGuest;
    this.onZoom = onZoom;
    this.onMarker = onMarker;
    this.onVisitors = onVisitors;
    this.menuBoardButton = menuBoardButton;
    this.onMenuBoard = onMenuBoard;
    this.onOrderMenu = onOrderMenu;
    this.onBaristaSpeech = onBaristaSpeech;
    this.canBaristaRespond = canBaristaRespond;
    this.onSpaceGap = onSpaceGap;
    this.onBlind = onBlind;
    this.onTablePropBlocked = onTablePropBlocked;
    this.onTablePropChange = onTablePropChange;
    this.onCheerNote = onCheerNote;
    this.onCheerNoteHover = onCheerNoteHover;
    this.spaceHeadroom = spaceHeadroom;
    this.frames = frames;
    this.renderer = renderer;
    this.renderer.shadowMap.needsUpdate = true;
    this.world = world;
    this.world.tabletopShadows = createTabletopShadows();
    this.interiorColor = indoorDay.clone();
    this.lightTint = new THREE.Color();
    this.lights = lights;
    this.cafe = cafe;
    this.map = map;
    this.cheerNotes = createCheerNote(this.cafe, this.map.menuBoard.slot + 1);
    this.hasUnreadCheer = false;
    this.barista = createCafeBarista(this.cafe, this.map.baristaStation, baristaSheet);
    this.baristaPin = new THREE.Vector3();
    this.mapBounds = roomBounds(this.map.root);
    this.space = 'cafe';
    this.myRoom = null;
    this.lamp = defaultLampAppearance;
    this.cafeLamp = defaultCafeLampAppearance;
    this.cafeLampFades = [];
    this.lensGlows = buildLensGlows(this.cafe);
    this.windowFlash = createWindowFlash(this.cafe);
    const clock = seoulClock();
    this.conditions = makeAtmosphere(clock.minutes, 'clear', seoulSolarDay(clock.day, clock.dateStamp));
    this.cafeConditions = cafeAtmosphere(this.conditions);
    this.conditionsChanged = true;
    this.flash = 0;
    this.skySeed = Math.floor(Math.random() * 0x7ffffffe) + 1;
    this.cloudField = createCloudField(this.skySeed);
    this.sunTransmission = 1;
    this.filteredSunlight = 1;
    this.moonTransmission = 1;
    this.filteredMoonlight = 1;
    this.street = null;
    this.seats = this.map.seats;
    this.visitors = new Map();
    this.displayLights = [];
    this.spritePixels = new WeakMap();
    this.hoverPointer = null;
    this.previewedSeat = null;
    this.reportPicking = false;
    this.reportGuestFocus = null;
    this.selectedGuest = null;
    this.selection = this.seats.find(seat => seat.id === defaultSeatId);
    this.seated = seated;
    this.player = buildCharacter(this.world);

    this.view = 'iso';
    this.avatar = 'woman';
    this.activity = 'idle';
    this.focusSessionActive = false;
    this.drink = 'mug';
    this.tableProp = tableProp;
    this.tablePropColor = tablePropColor;
    this.tablePropBlocked = false;
    this.coffeeAmount = { ms: fullCupMs, since: 0, until: 0 };
    this.coffeeCups = createTableDrinkPool();
    this.tableSetting = createTableSetting(this.world, this.coffeeCups);
    this.updateTableSetting();
    this.goalYaw = this.yaw = HOME_YAW;
    this.goalElevation = this.elevation = HOME_ELEVATION;
    this.goalZoom = this.zoom = 1;
    this.firstYaw = this.firstPitch = 0;
    this.firstHeightOffset = 0;
    this.aspect = 1;
    this.ortho = new THREE.OrthographicCamera(-10, 10, 8, -8, .02, 100);
    this.first = new THREE.PerspectiveCamera(65, 1, .055, 100);
    this.first.rotation.order = 'YXZ';
    this.firstFrustum = new THREE.Frustum();
    this.firstViewProjection = new THREE.Matrix4();
    this.frameTarget = new THREE.Vector3();
    this.isoPan = new THREE.Vector2();
    this.pickPoint = new THREE.Vector2();
    this.markerPoint = new THREE.Vector3();
    this.cast = new THREE.Raycaster();
    this.keys = new Set();

    this.cafePicks = seatPicks(this.seats, room.widthScale);
    this.wirePointer();
    this.resize();
    this.resetFirst();
    this.renderingSuspended = false;
    this.resizePending = false;
    this.raf = 0;
    this.roomAnimationTimer = 0;
    this.skyStart = this.lastTime = performance.now();
    this.frame = this.frame.bind(this);
    this.riverFrame = this.riverFrame.bind(this);
    this.invalidate();
    this.observer = new ResizeObserver(() => {
      // Keep the last frame available while the expanded timer covers the scene.
      this.resizePending = true;
      this.invalidate();
    });
    this.observer.observe(viewport);
  }

  resize() {
    const w = Math.max(1, Math.round(this.viewport.clientWidth / PIXEL_SCALE));
    const h = Math.max(1, Math.round(this.viewport.clientHeight / PIXEL_SCALE));
    const width = w * PIXEL_SCALE;
    const height = h * PIXEL_SCALE;
    this.renderer.setSize(w, h, false);
    this.canvas.style.width = width + 'px';
    this.canvas.style.height = height + 'px';
    this.canvas.style.marginLeft = (this.viewport.clientWidth - width) / 2 + 'px';
    this.canvas.style.marginTop = (this.viewport.clientHeight - height) / 2 + 'px';
    this.aspect = width / height;
    this.first.aspect = this.aspect;
    this.first.updateProjectionMatrix();
  }

  setView(view) {
    if (this.view === view) return;
    this.preparingInitialView?.abort();
    this.view = view;
    this.keys.clear();
    this.canvas.classList.remove('is-seat', 'is-blind', 'is-raising-blind');
    if (view === 'first') this.layoutFirst();
    if (view === 'first' && this.space === 'cafe' && !this.street) {
      this.prepareStreet();
    }
    this.applyLighting();
    this.invalidate();
  }

  setFirstHeightOffset(offset) {
    if (this.space === 'cafe' && !this.firstAtEntry) {
      const pitchDifference = cafeTablePitch(this.selection, offset) - cafeTablePitch(this.selection, this.firstHeightOffset);
      this.firstPitch = THREE.MathUtils.clamp(this.firstPitch + pitchDifference, -1.31, 1.31);
    }
    this.firstHeightOffset = offset;
    if (this.view === 'first') this.invalidate();
  }

  prepareStreet() {
    if (this.streetLoading) return;
    this.streetLoading = createStreet(this.cafe, this.frames, this.first.position, this.skySeed, this.cloudField,
      () => this.invalidate()).then(street => {
      this.street = street;
      street.setLook(this.cafeConditions);
      this.renderer.prepareStreet?.(street.root);
      this.invalidate();
    });
    this.streetLoading.catch(failure => {
      this.streetLoading = null;
      console.error(failure);
      this.invalidate();
    });
  }

  async prepareInitialView(onWarmProgress = () => {}) {
    const preparation = new AbortController();
    const { signal } = preparation;
    this.preparingInitialView = preparation;
    cancelAnimationFrame(this.raf);
    this.raf = 0;
    clearTimeout(this.roomAnimationTimer);
    this.roomAnimationTimer = 0;
    try {
      const firstCafeView = this.space === 'cafe' && this.view === 'first';
      if (firstCafeView) {
        this.layoutFirst();
        this.map.updateView(true, this.yaw, this.zoom);
        const exteriorVisible = this.seesStorefront();
        if (exteriorVisible) await this.streetLoading;
        else if (!this.renderer.prepareOpeningFrame) await this.streetLoading?.catch(() => {});
        if (signal.aborted) return;
        this.street?.setVisible(exteriorVisible);
        this.drawVisitors(performance.now(), false);
        if (this.renderer.prepareOpeningFrame) {
          await Promise.all([
            this.streetLoading?.then(() => this.street?.pendingInitialBake()),
            this.renderer.prepareOpeningFrame(this.world, this.first, this.street?.root, signal)
          ]);
        } else if (exteriorVisible) {
          await this.street?.pendingInitialBake();
        }
      }
      if (signal.aborted) return;
      this.frame(performance.now());
      onWarmProgress(0);
      let nearby = 0;
      let drinks = 0;
      let myRoom = 0;
      const report = () => onWarmProgress(.48 * nearby + .32 * drinks + .20 * myRoom);
      const opening = firstCafeView && this.street && this.renderer.prepareInitialFrame
        ? this.renderer.prepareInitialFrame(this.world, this.first, this.street.root, signal, progress => {
          nearby = progress;
          report();
        })
        : this.renderer.waitForFrame?.(signal);
      await Promise.all([
        Promise.resolve(opening).then(() => { nearby = 1; report(); }),
        this.prepareCoffeeCatalog(signal, progress => { drinks = progress; report(); }).then(() => { drinks = 1; report(); }),
        this.prepareMyRoom(signal, progress => { myRoom = progress; report(); })
      ]);
      this.initialViewReady = !signal.aborted;
    } catch (failure) {
      preparation.abort();
      throw failure;
    } finally {
      this.preparingInitialView = null;
      this.lastTime = performance.now();
      if (signal.aborted) this.invalidate();
      else {
        // The opening frame is already on the canvas. Leave the next draw
        // available for input before resuming the scene's idle updates.
        this.roomAnimationTimer = setTimeout(() => {
          this.roomAnimationTimer = 0;
          this.invalidate();
        }, ROOM_ANIMATION_MS);
      }
    }
  }

  buildMyRoom() {
    if (this.myRoom) return;
    this.myRoom = createMyRoom(this.world, this.skySeed, this.cloudField);
    this.myRoomBounds = roomBounds(this.myRoom.root);
    this.myRoomPicks = seatPicks(this.myRoom.seats, 1.05);
    this.myRoom.root.visible = false;
  }

  async prepareMyRoom(signal, onProgress = () => {}) {
    if (!this.renderer.prepareMyRoom) {
      onProgress(1);
      return;
    }
    const yieldToBrowser = () => globalThis.scheduler?.yield?.() ?? new Promise(resolve => setTimeout(resolve, 0));
    await yieldToBrowser();
    if (signal.aborted) return;
    this.buildMyRoom();
    if (this.space === 'cafe') this.myRoom.setConditions(this.conditions, false);
    onProgress(.18);
    await yieldToBrowser();
    if (signal.aborted) return;
    const river = await this.myRoom.preloadRiver(signal);
    await yieldToBrowser();
    if (signal.aborted) return;
    river.prepareShadows();
    onProgress(.36);
    const camera = this.first.clone();
    const { x, y, z } = this.myRoom.balconyView;
    camera.position.set(x, y, z);
    camera.rotation.set(-.14, 0, 0, 'YXZ');
    camera.far = 570;
    camera.zoom = THREE.MathUtils.clamp(this.aspect / 1.36, .53, .80);
    camera.updateProjectionMatrix();
    camera.updateMatrixWorld();
    await this.renderer.prepareMyRoom(this.world, this.ortho, camera, this.cafe, this.myRoom.root, river.surface,
      signal, progress => onProgress(.36 + .64 * progress));
  }

  setSpace(space, cafeSeat = defaultSeatId) {
    if (space === this.space || (space !== 'cafe' && space !== 'my-room')) return;
    this.preparingInitialView?.abort();
    this.coffeePreparation?.controller.abort();
    this.coffeePreparation = null;
    const solo = space === 'my-room';
    if (solo) this.buildMyRoom();
    this.space = space;
    this.cafe.visible = !solo;
    if (solo) {
      this.barista.clearGuestInteractions();
      this.onBaristaSpeech(null);
    }
    if (this.myRoom) this.myRoom.root.visible = solo;
    this.seats = solo ? this.myRoom.seats : this.map.seats;
    this.selection = this.seats.find(seat => seat.id === cafeSeat) ?? this.seats[0];
    this.seated = solo;
    this.hoverPointer = null;
    this.previewedSeat = null;
    this.canvas.classList.remove('is-blind', 'is-raising-blind');
    this.onBlind(solo ? this.myRoom.blind.openness : null);
    this.resetFirst();
    if (!solo && this.view === 'first' && !this.street) {
      this.layoutFirst();
      this.prepareStreet();
    }
    this.restoreView();
    this.updateTableSetting();
    this.conditionsChanged = true;
    this.invalidate();
    this.prepareRoomCoffee();
  }

  setConditions(look) {
    this.conditions = look;
    this.cafeConditions = cafeAtmosphere(look);
    this.conditionsChanged = true;
    this.invalidate();
  }

  setCloudAmount(amount) {
    if (this.cloudField.setClearAmount(amount)) this.invalidate();
  }

  setBlindOpenness(value) {
    if (this.space !== 'my-room' || !Number.isFinite(value)) return;
    const { blind } = this.myRoom;
    const previous = blind.openness;
    const openness = blind.setOpenness(value);
    if (openness === previous) return;
    this.onBlind(openness);
    this.conditionsChanged = true;
    this.invalidate();
  }

  toggleBlind() {
    if (this.space === 'my-room') this.setBlindOpenness(this.myRoom.blind.openness === 1 ? 0 : 1);
  }

  setLampSettings(settings, cafeSettings) {
    this.lamp = lampAppearance(settings);
    this.conditionsChanged = true;
    this.setCafeLampSettings(cafeSettings, settings);
  }

  setCafeLampSettings(settings, fallback) {
    const previous = this.cafeLampTarget;
    const target = cafeLampAppearance(settings, fallback);
    const now = performance.now();
    this.cafeLampTarget = target;
    this.cafeLampFades = previous && this.space === 'cafe' && !reducedMotion && !document.hidden
      ? target.groups.map(({ strength }, index) => {
        const old = previous.groups[index].strength;
        const fade = this.cafeLampFades[index];
        if (strength === old) return fade;
        if (!fade && (strength > 0) === (old > 0)) return undefined;
        const from = this.cafeLamp.groups[index].strength;
        if (from !== strength) return { from, start: now, duration: strength > from ? 300 : 420 };
      }) : [];
    this.updateCafeLamp(now);
    this.invalidate();
  }

  updateCafeLamp(now) {
    const target = this.cafeLampTarget;
    const strengths = this.cafeLampFades.map((fade, index) => {
      if (!fade) return undefined;
      const progress = (now - fade.start) / fade.duration;
      if (progress >= 1 || document.hidden || this.space !== 'cafe') {
        this.cafeLampFades[index] = undefined;
        return undefined;
      }
      const eased = THREE.MathUtils.smoothstep(progress, 0, 1);
      return THREE.MathUtils.lerp(fade.from, target.groups[index].strength, eased);
    });
    const fading = strengths.some(strength => strength !== undefined);
    this.cafeLamp = fading ? cafeLampFade(target, strengths) : target;
    this.lensGlows.setLampAppearance(this.cafeLamp);
    if (this.space === 'cafe') {
      this.map.setLampAppearance(this.cafeLamp, this.cafeConditions.interiorDaylight);
      this.renderer.setLampAppearance(this.cafeLamp, true, 0);
    }
    return fading;
  }

  applyLighting() {
    const first = this.view === 'first';
    const solo = this.space === 'my-room';
    const outside = solo ? this.conditions : this.cafeConditions;
    const look = solo ? myRoomLight(outside, this.myRoom.blind.openness, this.lamp) : first ? outside : {
      ...homeLight, strength: outside.strength, direct: outside.direct, interiorDaylight: outside.interiorDaylight
    };
    const windowLight = solo ? this.myRoom.windowLight(outside) : projectWindowLight(outside, cafeSunWindow);
    if (!solo) this.map.setLampAppearance(this.cafeLamp, outside.interiorDaylight);
    this.tableWindowLight = windowLight;
    const sunPosition = windowLight ? windowLight.direction.map(axis => axis * 14) : look.sun;
    const { sun, hemisphere, ambient } = this.lights;
    this.conditionsChanged = false;
    this.lightingAmbient = solo ? look.ambient : outside.ambient;
    this.applyFlash(first && outside.weather === 'storm' ? this.flash : 0);
    if (solo) {
      this.lightTint.setRGB(...look.surfaceTint);
      const spriteBrightness = Math.min(1, Math.sqrt(look.ambient) * .99 + look.direct * .06);
      this.player.material.color.setRGB(...look.surfaceTint.map(tint => tint * spriteBrightness), THREE.SRGBColorSpace);
    } else {
      this.lightTint.set('#fff');
      this.player.material.color.set('#fff');
    }
    hemisphere.color.set('#fff8e8').multiply(this.lightTint);
    ambient.color.set('#fff8ee').multiply(this.lightTint);
    sun.position.set(...sunPosition);
    sun.color.set(windowLight?.sourceColor ?? look.sunColor);
    this.directSun = look.direct;
    this.directShadow = look.shadow * look.direct;
    const shadowCamera = sun.shadow.camera;
    const shadowExtent = solo && windowLight ? 6.2 : 9.7;
    if (shadowCamera.right !== shadowExtent) {
      Object.assign(shadowCamera, { left: -shadowExtent, right: shadowExtent, top: shadowExtent, bottom: -shadowExtent });
      shadowCamera.updateProjectionMatrix();
    }
    const contactDaylight = solo ? outside.interiorDaylight * this.myRoom.blind.openness : look.interiorDaylight;
    this.renderer.setLight({ ...look, sun: sunPosition, ambient: this.lightingAmbient, cafeWindowOnly: !solo, contactDaylight },
      windowLight, sun.shadow);
    this.setSunTransmission(this.sunTransmission);
    this.renderer.setLampAppearance(this.cafeLamp, !solo, solo ? this.lamp.strength : 0);
    this.renderer.shadowMap.needsUpdate = true;
    this.interiorColor.copy(indoorNight).lerp(indoorDay, solo ? Math.min(1, look.ambient) : outside.interiorDaylight);
    if (solo) {
      this.myRoom.setConditions(outside, !reducedMotion && !document.hidden);
      this.myRoom.setLampAppearance(this.lamp);
      return;
    }
    if (first && this.street) {
      this.street.setLook(look);
      this.renderer.prepareStreet?.(this.street.root);
    }
  }

  setSunTransmission(value) {
    this.sunTransmission = value;
    this.lights.sun.intensity = 1.60 * this.directSun * value;
    this.lights.sun.shadow.intensity = this.directShadow * value;
    this.renderer.setSunTransmission(value, this.moonTransmission);
  }

  applyFlash(strength) {
    const base = this.lightingAmbient;
    this.flash = strength;
    this.lights.hemisphere.intensity = 1.74 * base + .59 * strength;
    this.lights.ambient.intensity = .43 * base + .21 * strength;
    this.renderer.setFlash?.(strength);
  }

  lookOutside() {
    if (this.view !== 'first') return;
    this.preparingInitialView?.abort();
    this.firstAtEntry = this.space === 'my-room';
    const { x, z } = this.selection;
    this.firstYaw = this.firstAtEntry ? .10 : Math.atan2(-.36 - x, z - 23.5);
    this.firstPitch = this.firstAtEntry ? -.10 : .018;
    this.clearKeys();
    this.invalidate();
  }

  setAvatar(avatar, drink = this.drink) {
    this.avatar = avatar;
    this.drink = drink;
    this.updateTableSetting();
    this.invalidate();
  }

  paintAvatarPreview(canvas, pose, avatar = this.avatar, angle = 1) {
    const context = canvas.getContext('2d');
    const image = this.frames[avatar](pose, angle).image;
    context.imageSmoothingEnabled = false;
    context.clearRect(0, 0, canvas.width, canvas.height);
    context.drawImage(image, 0, 0);
  }

  canPlaceProp(prop = this.tableProp) {
    const cafe = this.space === 'cafe';
    if (prop === 'none') return true;
    const visitors = cafe ? this.visitors.values() : [];
    const obstacles = cafe ? [] : this.myRoom.tabletopModels.flatMap(({ userData }) => (
      userData.tabletop === this.selection.tabletop ? userData.tabletopObstacles ?? [] : []
    ));
    return this.tableSetting.canPlaceProp(this.selection, this.drink, prop, visitors, obstacles);
  }

  updateTableSetting(blocked = this.seated && this.tableProp !== 'none' && !this.canPlaceProp()) {
    const newlyBlocked = blocked && !this.tablePropBlocked;
    this.tablePropBlocked = blocked;
    this.drinkTurn = null;
    this.tableSetting.update(this.selection, {
      cup: this.drink, prop: blocked ? 'none' : this.tableProp, propColor: this.tablePropColor
    }, this.seated);
    this.renderer.shadowMap.needsUpdate = true;
    this.updateCheerNotePlacement();
    if (newlyBlocked) this.onTablePropBlocked();
    this.onTablePropChange();
  }

  setCheerNote(unread) {
    if (this.hasUnreadCheer === unread) return;
    this.hasUnreadCheer = unread;
    this.updateCheerNotePlacement();
    this.invalidate();
  }

  updateCheerNotePlacement() {
    if (!this.hasUnreadCheer || !this.seated || this.space !== 'cafe') {
      if (this.cheerNotes.place(null)) this.renderer.shadowMap.needsUpdate = true;
      return;
    }
    const seat = this.selection;
    const occupied = [tabletopOccupiedSpace(seat, this.drink, this.tablePropBlocked ? 'none' : this.tableProp)];
    for (const guest of this.visitors.values()) {
      if (guest.seat !== seat && guest.seat.tabletop === seat.tabletop) {
        occupied.push(tabletopOccupiedSpace(guest.seat, guest.drink, guest.prop));
      }
    }
    const spot = findCheerNoteSpot(seat, occupied);
    if (this.cheerNotes.place(spot, seat.tabletop)) this.renderer.shadowMap.needsUpdate = true;
  }

  async prepareTableProp(prop, color, signal) {
    if (signal?.aborted || !this.seated || !this.canPlaceProp(prop) || this.preparingInitialView) return;
    const seat = this.selection;
    const pending = this.tablePropPreparation;
    if (pending?.signal === signal && pending.seat === seat && pending.prop === prop && pending.color === color) {
      return pending.work;
    }
    const upcoming = this.tableSetting.prepareProp(seat, prop, color);
    if (!upcoming) return;
    const camera = this.view === 'first' ? this.first : this.ortho;
    const work = this.renderer.prepareTableProp?.(this.world, camera, upcoming, signal);
    this.tablePropPreparation = { signal, seat, prop, color, work };
    await work;
  }

  setTableProp(prop, color) {
    if (prop !== 'none' && (!this.seated || !this.canPlaceProp(prop))) return false;
    if (this.tableProp === prop && this.tablePropColor === color && !this.tablePropBlocked) return true;
    this.tableProp = prop;
    this.tablePropColor = color;
    this.updateTableSetting(false);
    this.invalidate();
    return true;
  }

  async prepareCoffeeCatalog(signal, onProgress) {
    if (!this.renderer.prepareCoffee) return;
    const camera = this.view === 'first' ? this.first : this.ortho;
    const cafe = this.space === 'cafe';
    const buildModels = Object.keys(coffeeMenu).flatMap(choice => [
      () => this.coffeeCups.prepare(choice),
      ...(cafe ? [() => this.barista.prepareDrink(choice)] : [])
    ]);
    try {
      await this.renderer.prepareCoffee(this.world, camera, buildModels, signal, onProgress);
    } catch (failure) {
      console.warn(failure);
    }
  }

  prepareRoomCoffee() {
    this.coffeeCatalogPreparation?.abort();
    if (!this.initialViewReady || !this.renderer.prepareCoffee) return;
    const preparation = new AbortController();
    this.coffeeCatalogPreparation = preparation;
    this.prepareCoffeeCatalog(preparation.signal).then(() => {
      if (this.coffeeCatalogPreparation === preparation) this.coffeeCatalogPreparation = null;
    });
  }

  prepareCoffee(choice) {
    if (!validCoffee(choice) || !this.renderer.prepareCoffee || this.preparingInitialView ||
        this.renderer.context?.isContextLost?.()) return Promise.resolve();
    const { view, space } = this;
    const pending = this.coffeePreparation;
    if (pending?.choice === choice && pending.view === view && pending.space === space) return pending.work;
    pending?.controller.abort();
    const controller = new AbortController();
    const camera = view === 'first' ? this.first : this.ortho;
    const work = this.renderer.prepareCoffee(this.world, camera, [
      () => this.tableSetting.drink.prepare(choice),
      ...(space === 'cafe' ? [() => this.barista.prepareDrink(choice)] : [])
    ], controller.signal);
    this.coffeePreparation = { choice, view, space, controller, work };
    const clear = () => {
      if (this.coffeePreparation?.work === work) this.coffeePreparation = null;
    };
    work.then(clear, clear);
    return work;
  }

  stirDrink() {
    const { model } = this.tableSetting.drink;
    if (reducedMotion || !model.visible || this.drinkTurn) return;
    this.drinkTurn = { at: performance.now(), angle: model.rotation.y };
    this.invalidate();
  }

  updateDrinkTurn(now) {
    if (!this.drinkTurn) return 0;
    const { at, angle } = this.drinkTurn;
    const progress = Math.max(0, (now - at) / DRINK_TURN_MS);
    const { model } = this.tableSetting.drink;
    this.renderer.shadowMap.needsUpdate = true;
    if (progress >= 1) {
      model.rotation.y = angle;
      this.drinkTurn = null;
      return 0;
    }
    model.rotation.y = angle + TAU * THREE.MathUtils.smootherstep(progress, 0, 1);
    return Math.sin(Math.PI * progress);
  }

  setSeated(seated) {
    if (this.seated === seated) return;
    this.seated = seated;
    if (seated) this.resetFirst();
    this.updateTableSetting();
    this.invalidate();
  }

  setCoffeeAmount(sample) {
    this.coffeeAmount = sample;
    this.invalidate();
  }

  requestBarista(interaction) {
    if (this.space !== 'cafe' && !interaction.orderId) return;
    const receivedAt = interaction.receivedAt ?? Date.now();
    const brief = document.hidden || receivedAt < (this.baristaResumedAt ?? 0);
    this.barista.request({ ...interaction, receivedAt, brief });
    if (!document.hidden) this.invalidate();
  }

  setBaristaBackgrounded(hidden) {
    if (hidden) this.barista.pauseGuestInteractions();
    else this.baristaResumedAt = Date.now();
  }

  updateBarista(now, camera, tilt, motion) {
    const { loadOven: { door }, fridge: { doors: [left, right] }, iceMaker: { hatch } } = this.map.baristaStation;
    const rotations = [door.rotation.x, left.rotation.y, right.rotation.y, hatch.rotation.x];
    // Let room events posted by the socket worker catch up before speaking on return.
    const resumeDelay = (this.baristaResumedAt ?? 0) + BARISTA_RESUME_DELAY_MS - Date.now();
    const next = this.barista.update(now, camera, tilt, motion, resumeDelay <= 0 && this.canBaristaRespond());
    // Rebuild the renderer's shadow map when an appliance door changes position.
    if (door.rotation.x !== rotations[0] || left.rotation.y !== rotations[1]
      || right.rotation.y !== rotations[2] || hatch.rotation.x !== rotations[3]) {
      this.renderer.shadowMap.needsUpdate = true;
    }
    const speech = this.barista.speech;
    const point = speech && this.space === 'cafe' ? this.barista.speechPosition(this.baristaPin).project(camera) : null;
    this.onBaristaSpeech(speech, point);
    return resumeDelay > 0 ? Math.min(next, now + resumeDelay) : next;
  }

  setVisitors(members, serverTime) {
    const offset = Number.isFinite(serverTime) ? Date.now() - serverTime : 0;
    const current = new Set();
    for (const member of members) {
      const seat = this.map.seats.find(item => item.id === member.seat);
      if (!seat || !this.frames[member.avatar]) continue;
      const existing = this.visitors.get(member.id);
      const sprite = existing?.sprite ?? buildCharacter(this.cafe);
      const tableSetting = existing?.tableSetting ?? createTableSetting(this.cafe, this.coffeeCups);
      const focused = member.focused === true;
      if (focused !== existing?.focused) {
        tableSetting.setFocus(focused, performance.now(), Boolean(existing) && !reducedMotion && !document.hidden);
      }
      if (seat !== existing?.seat || member.drink !== existing?.drink || member.prop !== existing?.prop
        || member.propColor !== existing?.propColor || member.activity !== existing?.activity || focused !== existing?.focused) {
        this.renderer.shadowMap.needsUpdate = true;
      }
      sprite.userData.guest = member.id;
      const amount = {
        ms: Number.isFinite(member.drinkMs) ? member.drinkMs : fullCupMs,
        since: member.drinkAt + offset,
        until: member.drinkUntil + offset
      };
      if (!Number.isFinite(amount.since) || !Number.isFinite(amount.until)) amount.since = amount.until = 0;
      this.visitors.set(member.id, { ...member, seat, sprite, tableSetting, focused, amount });
      current.add(member.id);
    }
    for (const [id, { sprite, tableSetting }] of this.visitors) {
      if (current.has(id)) continue;
      sprite.removeFromParent();
      sprite.geometry.dispose();
      sprite.material.dispose();
      tableSetting.dispose();
      this.renderer.shadowMap.needsUpdate = true;
      this.visitors.delete(id);
    }
    const blocked = this.seated && this.space === 'cafe' && this.tableProp !== 'none' && !this.canPlaceProp();
    if (this.space === 'cafe' && this.seated && blocked !== this.tablePropBlocked) this.updateTableSetting(blocked);
    else this.updateCheerNotePlacement();
    this.invalidate();
  }

  setReportPicking(active) {
    this.reportPicking = active;
    this.reportGuestFocus = null;
    this.hoverPointer = null;
    this.invalidate();
  }

  setReportGuestFocus(id) {
    if (!this.reportPicking || this.reportGuestFocus === id) return;
    this.reportGuestFocus = id;
    this.invalidate();
  }

  setSelectedGuest(id) {
    if (this.selectedGuest === id) return;
    this.selectedGuest = id;
    this.invalidate();
  }

  previewSeat(seat) {
    if (this.previewedSeat === seat) return;
    this.previewedSeat = seat;
    this.invalidate();
  }

  setActivity(activity, focusSessionActive = activity === 'focus') {
    const activityChanged = this.activity !== activity;
    if (!activityChanged && this.focusSessionActive === focusSessionActive) return;
    this.activity = activity;
    if (activityChanged && this.drinkTurn) this.updateTableSetting();
    if (this.focusSessionActive !== focusSessionActive) {
      this.focusSessionActive = focusSessionActive;
      this.tableSetting.setFocus(focusSessionActive, performance.now(), !reducedMotion && !document.hidden);
      if (this.tableSetting.prop) this.renderer.shadowMap.needsUpdate = true;
    }
    this.invalidate();
  }

  setSeat(id) {
    const seat = this.seats.find(item => item.id === id);
    if (!seat || seat === this.selection) return;
    this.selection = seat;
    this.updateTableSetting();
    this.resetFirst();
    this.invalidate();
  }

  restoreView() {
    this.clearKeys();
    this.isoPan.set(0, 0);
    if (this.view === 'iso') {
      this.goalYaw = this.yaw = HOME_YAW;
      this.goalElevation = this.elevation = HOME_ELEVATION;
      this.goalZoom = this.zoom = 1;
      this.onZoom(1, MIN_ZOOM, MAX_ZOOM);
    } else {
      this.resetFirst();
    }
    this.invalidate();
  }

  zoomBy(factor) {
    if (this.view !== 'iso') return;
    this.goalZoom = THREE.MathUtils.clamp(this.goalZoom * factor, MIN_ZOOM, MAX_ZOOM);
    this.onZoom(this.goalZoom, MIN_ZOOM, MAX_ZOOM);
    this.invalidate();
  }

  setKey(code, held) {
    if (held) {
      if (this.keys.has(code)) return;
      this.keys.add(code);
      this.lastTime = performance.now();
      this.preparingInitialView?.abort();
    } else if (!this.keys.delete(code)) {
      return;
    }
    this.invalidate();
  }

  clearKeys() {
    this.keys.clear();
  }

  resetFirst() {
    this.firstAtEntry = false;
    const { heading } = this.selection;
    const atBalcony = this.selection === this.myRoom?.balconySeat;
    this.firstYaw = atBalcony ? .16 : Math.PI - heading;
    this.firstPitch = this.space === 'cafe' ? cafeTablePitch(this.selection, this.firstHeightOffset) : atBalcony ? -.105 : .015;
  }

  adjustLook(dx, dy) {
    if (this.view === 'iso') {
      this.goalYaw -= dx * .0076;
      this.goalElevation = THREE.MathUtils.clamp(this.goalElevation + dy * .0048, .24, 1.23);
    } else {
      this.firstYaw += dx * .0043;
      this.firstPitch = THREE.MathUtils.clamp(this.firstPitch - dy * .0043, -1.31, 1.31);
    }
    this.invalidate();
  }

  useKeys(dt) {
    const arrowX = Number(this.keys.has('ArrowRight')) - Number(this.keys.has('ArrowLeft'));
    const arrowY = Number(this.keys.has('ArrowDown')) - Number(this.keys.has('ArrowUp'));
    if (arrowX || arrowY) this.adjustLook(arrowX * dt * 176, arrowY * dt * 151);

    if (this.view !== 'iso') return;
    const panX = Number(this.keys.has('KeyD')) - Number(this.keys.has('KeyA'));
    const panY = Number(this.keys.has('KeyW')) - Number(this.keys.has('KeyS'));
    if (!panX && !panY) return;
    const { left, right, top, bottom } = this.ortho;
    const width = right - left, height = top - bottom;
    const step = height * .5 * dt / (this.zoom * Math.hypot(panX, panY));
    const limit = Math.min(width, height) * .42;
    this.isoPan.set(
      THREE.MathUtils.clamp(this.isoPan.x + panX * step, -limit, limit),
      THREE.MathUtils.clamp(this.isoPan.y + panY * step, -limit, limit)
    );
  }

  pointerRay(event, inside = true) {
    const rect = this.canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return null;
    if (inside && (event.clientX < rect.left || event.clientY < rect.top || event.clientX > rect.right || event.clientY > rect.bottom)) return null;
    this.pickPoint.set((event.clientX - rect.left) / rect.width * 2 - 1, 1 - (event.clientY - rect.top) / rect.height * 2);
    const camera = this.view === 'iso' ? this.ortho : this.first;
    camera.updateMatrixWorld();
    this.cast.setFromCamera(this.pickPoint, camera);
    return this.cast.ray;
  }

  roomBlocksPick(distance, props = []) {
    // Use the visible room geometry so cutaway walls never block a click.
    const blockers = [];
    const collect = mesh => {
      if (mesh.isMesh && !mesh.material.transparent && !mesh.material.alphaTest) blockers.push(mesh);
    };
    const roomRoot = this.space === 'my-room' ? this.myRoom.root : this.map.root;
    roomRoot.traverseVisible(collect);
    for (const model of props) model.traverseVisible(collect);
    const far = this.cast.far;
    this.cast.far = distance;
    const blocked = this.cast.intersectObjects(blockers, false).length > 0;
    this.cast.far = far;
    return blocked;
  }

  menuBoardHit() {
    const hit = this.cast.intersectObject(this.map.menuBoard.mesh, false)[0];
    return Boolean(hit && !this.roomBlocksPick(hit.distance - .04));
  }

  spriteHitIsOpaque({ object, uv }) {
    const image = object.material.map?.image;
    if (!image || !uv) return false;
    let pixels = this.spritePixels.get(image);
    if (!pixels) {
      pixels = image.getContext('2d').getImageData(0, 0, image.width, image.height).data;
      this.spritePixels.set(image, pixels);
    }
    const x = Math.min(image.width - 1, Math.max(0, Math.floor(uv.x * image.width)));
    const y = Math.min(image.height - 1, Math.max(0, Math.floor((1 - uv.y) * image.height)));
    return pixels[(y * image.width + x) * 4 + 3] >= 128;
  }

  ownDrinkDistance() {
    const { drink, models } = this.tableSetting;
    const distance = drink.hitDistance(this.cast);
    if (distance === Infinity) return distance;
    if (this.roomBlocksPick(distance - .004, models.filter(model => model !== drink.model))) return Infinity;
    return this.playerBlocksPick(distance) ? Infinity : distance;
  }

  playerBlocksPick(distance) {
    if (!this.player.visible) return false;
    this.player.updateWorldMatrix(true, false);
    return this.cast.intersectObject(this.player, false)
      .some(hit => hit.distance < distance && this.spriteHitIsOpaque(hit));
  }

  pick(event) {
    const ray = this.pointerRay(event);
    if (!ray) return null;
    const drinkDistance = this.reportPicking ? Infinity : this.ownDrinkDistance();
    if (this.space === 'my-room') {
      if (drinkDistance < Infinity) return { drink: true };
      const blindY = this.myRoom.blind.hit(ray, this.tableSetting.propDistance(this.cast));
      if (blindY !== null) return { blindY };
      const candidates = this.myRoomPicks.filter(mesh => mesh.userData.seat !== this.selection);
      const hit = this.cast.intersectObjects(candidates, false)[0];
      if (hit && this.myRoom.seatVisible(ray, hit.distance, this.view === 'first')) {
        const seat = hit.object.userData.seat;
        return this.canSelectSeat(seat) ? { seat } : null;
      }
      if (this.canSelectSeat(this.myRoom.balconySeat) && this.myRoom.entranceHit(ray)) {
        return { seat: this.myRoom.balconySeat };
      }
      return null;
    }
    let noteDistance = Infinity;
    if (!this.reportPicking && this.cheerNotes.model.visible) {
      const note = this.cheerNotes.model;
      note.updateWorldMatrix(true, true);
      const sheets = note.children.filter(mesh => mesh.visible);
      const hit = this.cast.intersectObjects(sheets, false)[0];
      if (hit && hit.distance < drinkDistance && !this.playerBlocksPick(hit.distance)) {
        const props = [...this.tableSetting.models];
        for (const { tableSetting } of this.visitors.values()) props.push(...tableSetting.models);
        if (!this.roomBlocksPick(hit.distance - .001, props)) noteDistance = hit.distance;
      }
    }
    const sprites = [...this.visitors.values()].map(visitor => visitor.sprite).filter(sprite => sprite.visible);
    for (const sprite of sprites) sprite.updateWorldMatrix(true, false);
    for (const hit of this.cast.intersectObjects(sprites, false)) {
      if (hit.distance >= Math.min(drinkDistance, noteDistance)) break;
      if (this.spriteHitIsOpaque(hit)) return { guest: hit.object.userData.guest };
    }
    if (noteDistance < drinkDistance) return { cheerNote: true };
    if (drinkDistance < Infinity) return { drink: true };
    if (this.reportPicking) return null;
    if (this.menuBoardHit()) return { menuBoard: true };
    // The active chair surrounds the first-person camera; ignore its pick volume.
    const candidates = this.view === 'first'
      ? this.cafePicks.filter(mesh => mesh.userData.seat.id !== this.selection.id)
      : this.cafePicks;
    const seat = this.cast.intersectObjects(candidates, false)[0]?.object.userData.seat;
    return seat && this.canSelectSeat(seat) ? { seat } : null;
  }

  wirePointer() {
    const pressed = new Map();
    let drag;
    let pinch;
    const hover = event => {
      if (event.pointerType !== 'mouse' || pressed.size) return;
      this.hoverPointer = { clientX: event.clientX, clientY: event.clientY };
      this.invalidate();
    };
    const clearHover = () => {
      if (!this.hoverPointer) return;
      this.hoverPointer = null;
      this.invalidate();
    };
    this.canvas.addEventListener('pointerenter', hover);
    this.canvas.addEventListener('pointerleave', event => {
      if (event.relatedTarget !== this.menuBoardButton) clearHover();
    });
    this.menuBoardButton?.addEventListener('pointerleave', clearHover);
    window.addEventListener('blur', clearHover);
    this.canvas.addEventListener('pointerdown', event => {
      if (event.button !== 0 || drag?.blind) return;
      clearHover();
      this.canvas.focus({ preventScroll: true });
      this.canvas.setPointerCapture(event.pointerId);
      pressed.set(event.pointerId, { x: event.clientX, y: event.clientY });
      if (pressed.size === 1) {
        const blindY = this.space === 'my-room' ? this.pick(event)?.blindY : undefined;
        const blind = blindY == null ? null : { y: blindY, start: this.myRoom.blind.openness, view: this.view };
        drag = { id: event.pointerId, x: event.clientX, y: event.clientY, moved: false, blind };
        if (blind) this.canvas.classList.add('is-raising-blind');
      } else if (pressed.size === 2 && this.view === 'iso') {
        const [a, b] = [...pressed.values()];
        pinch = Math.hypot(a.x - b.x, a.y - b.y);
        drag = null;
      }
    });
    this.canvas.addEventListener('pointermove', event => {
      if (pressed.has(event.pointerId)) pressed.set(event.pointerId, { x: event.clientX, y: event.clientY });
      if (pinch && pressed.size === 2) {
        const [a, b] = [...pressed.values()];
        const distance = Math.hypot(a.x - b.x, a.y - b.y);
        if (distance > 12) {
          this.zoomBy(distance / pinch);
          pinch = distance;
        }
      } else if (drag?.id === event.pointerId) {
        const dx = event.clientX - drag.x;
        const dy = event.clientY - drag.y;
        if (drag.moved || Math.hypot(dx, dy) >= 3) {
          drag.moved = true;
          if (drag.blind) {
            if (this.space !== 'my-room' || this.view !== drag.blind.view) return;
            const ray = this.pointerRay(event, false);
            const { blind } = this.myRoom;
            const point = ray && blind.project(ray);
            if (point) this.setBlindOpenness(drag.blind.start + (point.y - drag.blind.y) / blind.travel);
          } else {
            drag.x = event.clientX;
            drag.y = event.clientY;
            this.canvas.classList.add('is-dragging');
            this.adjustLook(dx, dy);
          }
        }
      } else hover(event);
    });
    const end = event => {
      pressed.delete(event.pointerId);
      if (drag?.id === event.pointerId) {
        if (event.type === 'pointerup' && !drag.moved) {
          if (drag.blind && this.view === drag.blind.view) this.toggleBlind();
          else {
            const target = this.pick(event);
            if (target?.drink) this.stirDrink();
            else if (target?.cheerNote) this.onCheerNote();
            else if (target?.guest) this.onGuest(target.guest);
            else if (target?.menuBoard) this.onOrderMenu();
            else this.onSeat(target?.seat ?? null);
          }
        }
        drag = null;
      }
      if (pressed.size < 2) pinch = null;
      if (pressed.size === 0) this.canvas.classList.remove('is-dragging', 'is-raising-blind');
      if (event.type === 'pointerup' && event.pointerType === 'mouse' &&
          document.elementFromPoint(event.clientX, event.clientY) === this.canvas) hover(event);
    };
    for (const event of ['pointerup', 'pointercancel', 'lostpointercapture']) {
      this.canvas.addEventListener(event, end);
    }
    this.canvas.addEventListener('wheel', event => {
      if (this.view !== 'iso' || event.ctrlKey || event.metaKey) return;
      event.preventDefault();
      if (drag?.blind) return;
      const units = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? 100 : 1;
      const delta = THREE.MathUtils.clamp(event.deltaY * units, -220, 220);
      this.zoomBy(Math.exp(-delta * .00235));
    }, { passive: false });
    this.renderer.context?.canvas.addEventListener('webglcontextrestored', () => {
      this.renderer.shadowMap.needsUpdate = true;
      this.invalidate();
      this.prepareRoomCoffee();
    });
    this.renderer.context?.canvas.addEventListener('webglcontextlost', () => {
      this.preparingInitialView?.abort();
      this.coffeeCatalogPreparation?.abort();
      this.coffeePreparation?.controller.abort();
      this.coffeePreparation = null;
      cancelAnimationFrame(this.raf);
      clearTimeout(this.roomAnimationTimer);
      this.raf = this.roomAnimationTimer = 0;
    });
  }

  drawCharacter(sprite, seat, avatar, pose) {
    const { x, z, heading, height } = seat;
    const cameraAngle = this.view === 'iso'
      ? this.yaw
      : Math.atan2(this.selection.x - x, this.selection.z - z);
    const sector = Math.round((heading - cameraAngle) / (TAU / 8));
    const angle = (sector % 8 + 8) % 8;
    const tilt = this.view === 'iso' ? -.47 * this.elevation : 0;
    sprite.position.set(x, .81 * Math.cos(tilt) + height - .39, z);
    sprite.rotation.set(tilt, cameraAngle, 0);
    const texture = this.frames[avatar](pose, angle);
    if (!sprite.material.map) sprite.material.needsUpdate = true;
    sprite.material.map = texture;
  }

  layoutIso() {
    const solo = this.space === 'my-room';
    const horizontal = Math.cos(this.elevation) * 23;
    const targetY = (solo ? 1.69 : 1.80) - THREE.MathUtils.clamp((this.zoom - 1) * .66, 0, .62);
    const targetZ = solo ? -.58 : (room.frontZ + room.backZ) / 2 - .04;
    this.frameTarget.set(0, targetY, targetZ);
    this.ortho.position.set(
      Math.sin(this.yaw) * horizontal, targetY + Math.sin(this.elevation) * 23,
      Math.cos(this.yaw) * horizontal + targetZ
    );
    this.ortho.lookAt(this.frameTarget);
    this.ortho.updateMatrixWorld();
    const tallView = THREE.MathUtils.clamp((1.2 - this.aspect) * 2.3, 0, 1.4);
    const modelTop = highestPoint(solo ? this.myRoomBounds : this.mapBounds, this.ortho);
    const viewHeight = Math.max(1, this.viewport.clientHeight);
    const headroom = Math.min(this.spaceHeadroom(), viewHeight * .23);
    const fitHeight = modelTop / (1 - 2 * headroom / viewHeight);
    const halfHeight = Math.max(solo ? 5.06 + tallView * .48 : 7.28 + tallView,
      (solo ? 5.35 : 9.70) / this.aspect, fitHeight);
    const { x, y } = this.isoPan;
    this.ortho.left = x - halfHeight * this.aspect;
    this.ortho.right = x + halfHeight * this.aspect;
    this.ortho.top = y + halfHeight;
    this.ortho.bottom = y - halfHeight;
    this.ortho.zoom = this.zoom;
    this.ortho.updateProjectionMatrix();
    this.onSpaceGap((1 - (modelTop - y) * this.zoom / halfHeight) * viewHeight / 2);
  }

  layoutFirst() {
    const solo = this.space === 'my-room';
    const far = solo ? 570 : 217;
    const atBalcony = solo && this.selection === this.myRoom.balconySeat;
    // Keep the cup in view beside the seated sightline on narrow screens.
    const zoom = atBalcony ? THREE.MathUtils.clamp(this.aspect / 1.36, .53, .80)
      : solo ? 1 : Math.min(1, this.aspect / .94);
    if (this.first.far !== far || this.first.zoom !== zoom) {
      this.first.far = far;
      this.first.zoom = zoom;
      this.first.updateProjectionMatrix();
    }
    const { x, z, height } = this.selection;
    const eye = this.firstAtEntry && solo ? this.myRoom.entryEye
      : atBalcony ? this.myRoom.balconyView : { x, y: height + .85, z };
    this.first.position.set(eye.x, eye.y + this.firstHeightOffset, eye.z);
    this.first.rotation.set(this.firstPitch, -this.firstYaw, 0, 'YXZ');
    this.first.updateMatrixWorld();
  }

  speakerDistance() {
    let speaker = this.map.speaker;
    if (this.space === 'my-room') {
      const { tabletop } = this.myRoom.seats[0];
      speaker = { x: tabletop.x, y: tabletop.y + .2, z: tabletop.z };
    }
    const { x, z, height } = this.selection;
    const eye = this.view === 'first' ? this.first.position : { x, y: height + .85, z };
    return Math.hypot(eye.x - speaker.x, eye.y - speaker.y, eye.z - speaker.z);
  }

  drawVisitors(now, motion) {
    const occupied = new Set(this.seated ? [this.selection.id] : []);
    let propsMoving = false;
    for (const visitor of this.visitors.values()) {
      const { seat, sprite, avatar, activity, drink, prop, propColor, tableSetting } = visitor;
      sprite.visible = !occupied.has(seat.id);
      if (visitor.layoutVisible !== sprite.visible) {
        tableSetting.update(seat, { cup: drink, prop, propColor }, sprite.visible);
        visitor.layoutVisible = sprite.visible;
      }
      if (!sprite.visible) continue;
      if (tableSetting.animate(now, motion)) propsMoving = true;
      occupied.add(seat.id);
      this.drawCharacter(sprite, seat, avatar, activity);
    }
    return propsMoving;
  }

  updateCoffee(camera, time, motion, cafe, stir) {
    const now = Date.now();
    let animated = false;
    let draining = false;
    const update = (coffee, sample, mix = 0) => {
      if (!coffee.animate(sample, now, time, camera, motion, mix)) return;
      animated = true;
      if (sample.until > now && remainingCoffee(sample, now) > 0) draining = true;
    };
    update(this.tableSetting.drink, this.coffeeAmount, stir);
    if (cafe) {
      for (const { tableSetting, amount } of this.visitors.values()) update(tableSetting.drink, amount);
    }
    return { animated, draining };
  }

  trackMenuBoard(listener) {
    this.menuBoardGuide = listener;
    if (listener) this.invalidate();
  }

  projectMenuBoardBounds() {
    const { mesh } = this.map.menuBoard;
    if (!mesh.geometry.boundingSphere) mesh.geometry.computeBoundingSphere();
    const { center, radius } = mesh.geometry.boundingSphere;
    const camera = this.ortho;
    const point = this.markerPoint.copy(center).applyMatrix4(mesh.matrixWorld).project(camera);
    const { left, top, width, height } = this.canvas.getBoundingClientRect();
    const worldRadius = radius * mesh.matrixWorld.getMaxScaleOnAxis();
    const [scaleX, , , , , scaleY] = camera.projectionMatrix.elements;
    const halfWidth = scaleX * worldRadius * width / 2;
    const halfHeight = scaleY * worldRadius * height / 2;
    const x = left + (1 + point.x) * width / 2;
    const y = top + (1 - point.y) * height / 2;
    return new DOMRect(Math.round(x - halfWidth), Math.round(y - halfHeight),
      Math.ceil(halfWidth * 2), Math.ceil(halfHeight * 2));
  }

  projectMarkers(camera) {
    const target = this.hoverPointer ? this.pick(this.hoverPointer) : null;
    const blind = target?.blindY != null;
    this.canvas.classList.toggle('is-seat', Boolean(target) && !blind);
    this.canvas.classList.toggle('is-blind', Boolean(blind));
    const tooltip = blind ? t('블라인드를 위아래로 끌기') : target?.drink ? t('컵 섞기') : '';
    if (this.canvas.title !== tooltip) this.canvas.title = tooltip;
    const board = this.map.menuBoard;
    const menu = target?.menuBoard ? this.markerPoint.copy(board.anchor).project(camera) : null;
    const menuVisible = menu && menu.z >= -1 && menu.z <= 1;
    this.onMenuBoard(menuVisible ? menu : null);
    const menuOutline = menuVisible && !this.menuBoardButton?.hidden ? { slot: board.slot, bounds: board.mesh } : undefined;
    const noteOutline = target?.cheerNote ? this.cheerNotes.outline : undefined;
    const note = noteOutline ? this.cheerNotes.model.getWorldPosition(this.markerPoint) : null;
    if (note) {
      note.y += .09;
      note.project(camera);
    }
    this.onCheerNoteHover(note && note.z >= -1 && note.z <= 1 ? note : null);
    const interactionOutline = noteOutline ?? menuOutline;
    const hovered = target?.guest ?? this.reportGuestFocus;
    const markers = [];
    let outlined;
    for (const { id, nickname, sprite } of this.visitors.values()) {
      if (!sprite.visible) continue;
      if (id === (this.reportPicking ? hovered : this.selectedGuest)) outlined = sprite;
      this.markerPoint.copy(sprite.position);
      this.markerPoint.y += .92;
      this.markerPoint.project(camera);
      const { x, y, z } = this.markerPoint;
      markers.push({ id, nickname, point: z >= -1 && z <= 1 ? { x, y } : null });
    }
    this.onVisitors(markers, hovered);
    const seat = this.reportPicking ? null : this.previewedSeat ?? (!blind ? target?.seat : null);
    if (!seat || !this.canSelectSeat(seat)) {
      this.onSeatMarker(null);
      return { outlined, modelOutline: interactionOutline };
    }
    const index = this.seats.indexOf(seat);
    const picks = this.space === 'cafe' ? this.cafePicks : this.myRoomPicks;
    const desk = this.space === 'my-room' && seat !== this.myRoom.balconySeat;
    const y = seat.kind === 'bench' ? .67 : desk ? 1.49 : 1.16;
    const point = this.markerPoint.set(seat.x, y, seat.z).project(camera);
    this.onSeatMarker(seat, point.z >= -1 && point.z <= 1 ? point : null, seat === this.previewedSeat);
    return { outlined, modelOutline: interactionOutline ?? { slot: index + 1, bounds: picks[index] } };
  }

  riverFrame(now) {
    if (document.hidden) {
      this.raf = 0;
      return;
    }
    // Keep the panorama on its own cadence while the camera is still.
    if (Math.floor(now / riverFrameMs) === Math.floor(this.lastTime / riverFrameMs)) {
      this.raf = requestAnimationFrame(this.riverFrame);
      return;
    }
    this.frame(now);
  }

  seesStorefront() {
    return Math.cos(this.firstYaw) < .83 && this.firstFrustum.setFromProjectionMatrix(
      this.firstViewProjection.multiplyMatrices(this.first.projectionMatrix, this.first.matrixWorldInverse)
    ).intersectsBox(storefrontViewBounds);
  }

  frame(now) {
    this.raf = 0;
    if (this.renderer.context?.isContextLost?.()) return;
    if (this.space === 'cafe' && this.view === 'first' && this.streetLoading && !this.street) return;
    const interactive = !this.preparingInitialView && !this.renderingSuspended;
    // Keep recent input in the browser until the renderer can accept a complete frame.
    if (interactive && this.renderer.canSubmitFrame?.() === false) {
      this.invalidate();
      return;
    }
    if (this.resizePending) {
      // Resizing clears the canvas, so draw the new frame before returning to the browser.
      this.resizePending = false;
      this.resize();
    }
    const elapsed = (now - this.lastTime) / 1000;
    const dt = Math.max(.001, Math.min(elapsed, .075));
    this.lastTime = now;
    if (this.keys.size) this.useKeys(dt);
    const smoothing = reducedMotion ? 1 : 1 - Math.exp(-18.5 * dt);
    const delta = Math.max(Math.abs(this.goalYaw - this.yaw), Math.abs(this.goalElevation - this.elevation), Math.abs(this.goalZoom - this.zoom));
    const settled = delta < .0007;
    this.yaw = settled ? this.goalYaw : THREE.MathUtils.lerp(this.yaw, this.goalYaw, smoothing);
    this.elevation = settled ? this.goalElevation : THREE.MathUtils.lerp(this.elevation, this.goalElevation, smoothing);
    this.zoom = settled ? this.goalZoom : THREE.MathUtils.lerp(this.zoom, this.goalZoom, smoothing);

    const isFirst = this.view === 'first';
    const cafe = this.space === 'cafe';
    const atBalcony = !cafe && this.selection === this.myRoom.balconySeat;
    const canAnimate = !reducedMotion && !document.hidden;
    const fadingCafeLamps = this.cafeLampFades.some(Boolean) && this.updateCafeLamp(now);
    const time = canAnimate ? now : 710;
    const step = canAnimate ? Math.max(0, Math.min(elapsed, .20)) : 0;
    const skySeconds = canAnimate ? Math.max(0, (now - this.skyStart) / 1000) : 0;
    const weather = cafe ? this.cafeConditions : this.conditions;
    const sunlight = this.cloudField.sunlight(weather, skySeconds);
    const moonlight = this.cloudField.moonlight(weather, skySeconds);
    const lightBlend = this.conditionsChanged || !canAnimate ? 1 : 1 - Math.exp(-step / .18);
    this.filteredSunlight = THREE.MathUtils.lerp(this.filteredSunlight, sunlight, lightBlend);
    this.filteredMoonlight = THREE.MathUtils.lerp(this.filteredMoonlight, moonlight, lightBlend);
    const transmission = Math.round(72 * this.filteredSunlight) / 72;
    const moonTransmission = Math.round(72 * this.filteredMoonlight) / 72;
    const transmissionChanged = transmission !== this.sunTransmission || moonTransmission !== this.moonTransmission;
    this.moonTransmission = moonTransmission;
    if (this.conditionsChanged) {
      this.sunTransmission = transmission;
      this.applyLighting();
    } else if (transmissionChanged) this.setSunTransmission(transmission);
    if (isFirst) this.layoutFirst();
    let riverVisible = false;
    if (cafe) this.map.updateView(isFirst, this.yaw, this.zoom);
    else riverVisible = this.myRoom.updateView(isFirst ? this.first : null, this.yaw, atBalcony);
    this.world.background = isFirst ? this.interiorColor : null;
    // A turn toward a side wall can pass the yaw threshold before the storefront enters the view.
    const exteriorVisible = cafe && isFirst && this.seesStorefront();
    this.street?.setVisible(exteriorVisible);
    const advanceStreet = cafe && isFirst && this.street && (exteriorVisible || this.conditions.weather === 'storm');
    if (cafe) {
      const strike = advanceStreet ? this.street.animate(step, skySeconds, transmission) : null;
      const flash = cafeFlashStrength(strike);
      this.windowFlash.setFlash(strike, flash);
      if (flash !== this.flash) this.applyFlash(flash);
    }
    const visitorsMoving = cafe && this.drawVisitors(now, canAnimate);
    const stir = this.updateDrinkTurn(now);
    const propMoving = this.tableSetting.animate(now, canAnimate) || visitorsMoving;
    if (propMoving) this.renderer.shadowMap.needsUpdate = true;
    const tabletopModels = [...this.tableSetting.models];
    let propAnimated = this.tableSetting.animated;
    let propAnimationAt = this.tableSetting.nextAnimationAt;
    const displayLights = this.displayLights;
    displayLights.length = 0;
    collectDisplayEmitter(displayLights, this.tableSetting.displayEmitter);
    if (cafe) {
      if (this.cheerNotes.model.visible) tabletopModels.push(this.cheerNotes.model);
      for (const { sprite, tableSetting } of this.visitors.values()) {
        tabletopModels.push(...tableSetting.models);
        if (sprite.visible) {
          collectDisplayEmitter(displayLights, tableSetting.displayEmitter);
          propAnimated ||= tableSetting.animated;
          propAnimationAt = Math.min(propAnimationAt, tableSetting.nextAnimationAt);
        }
      }
      for (const { sprite, seat } of this.visitors.values()) {
        if (sprite.visible) lightAvatarFromDisplays(sprite.material.userData.displayLight.value, sprite, seat, displayLights);
      }
    } else {
      tabletopModels.push(...this.myRoom.tabletopModels);
    }
    const windowTransmission = this.tableWindowLight?.moonlit ? moonTransmission : transmission;
    this.world.tabletopShadows.update(tabletopModels, this.tableWindowLight, windowTransmission,
      cafe ? this.cafeLamp : null, cafe ? null : this.myRoom.tabletopLights);
    this.player.visible = this.seated && !isFirst;
    let animatedRoom = false;
    let baristaAt = Infinity;
    const updateBarista = cafe || this.barista.servingLocalOrder;
    let coffee;
    if (isFirst) {
      this.onSpaceGap(null);
      this.lensGlows.update(cafe ? this.first : null, this.conditions.strength);
      this.onMarker(null);
      if (!cafe) {
        const { active, strike, doorMoved } = this.myRoom.animate(time, this.first, step, skySeconds, transmission);
        if (doorMoved) this.renderer.shadowMap.needsUpdate = true;
        const flash = cafeFlashStrength(strike) * (atBalcony ? 1 : this.myRoom.blind.openness);
        if (flash !== this.flash) this.applyFlash(flash);
        animatedRoom = active;
      }
      coffee = this.updateCoffee(this.first, time, canAnimate, cafe, stir);
      if (updateBarista) baristaAt = this.updateBarista(now, this.first, 0, canAnimate);
      const { outlined, modelOutline } = this.projectMarkers(this.first);
      this.renderer.render(this.world, this.first, outlined, modelOutline, !this.renderingSuspended);
    } else {
      const { x, z, height } = this.selection;
      this.lensGlows.update(null);
      if (this.seated) {
        this.drawCharacter(this.player, this.selection, this.avatar, this.activity);
        lightAvatarFromDisplays(this.player.material.userData.displayLight.value, this.player, this.selection, displayLights);
      }
      this.layoutIso();
      if (updateBarista) baristaAt = this.updateBarista(now, this.ortho, -.30 * this.elevation, canAnimate);
      if (cafe && this.menuBoardGuide) this.menuBoardGuide(this.projectMenuBoardBounds());
      if (!cafe) {
        const { active, doorMoved } = this.myRoom.animate(time, this.ortho, 0, skySeconds, transmission);
        if (doorMoved) this.renderer.shadowMap.needsUpdate = true;
        animatedRoom = active;
      }
      coffee = this.updateCoffee(this.ortho, time, canAnimate, cafe, stir);
      const { outlined, modelOutline } = this.projectMarkers(this.ortho);
      this.renderer.render(this.world, this.ortho, outlined, modelOutline, !this.renderingSuspended);
      this.markerPoint.set(x, cafe ? this.player.position.y + .92 : height + 1.31, z).project(this.ortho);
      this.onMarker(this.seated ? { x: this.markerPoint.x, y: this.markerPoint.y } : null);
    }
    if (interactive) this.renderer.markSubmittedFrame?.();
    if (this.preparingInitialView) return;
    if (!settled || this.keys.size || fadingCafeLamps || (canAnimate && (advanceStreet || this.drinkTurn || propMoving))) this.invalidate();
    else if (canAnimate && riverVisible) this.raf = requestAnimationFrame(this.riverFrame);
    else {
      let nextFrame = Math.min(baristaAt, canAnimate ? propAnimationAt : Infinity);
      const movingCloudShadows = this.conditions.sunOpacity > .012 || (this.tableWindowLight?.moonlit && this.cloudField.clearAmount > 0);
      const periodic = canAnimate && (animatedRoom || propAnimated || coffee.animated || movingCloudShadows);
      if (periodic || (!document.hidden && coffee.draining)) {
        const interval = animatedRoom || propAnimated ? ROOM_ANIMATION_MS : coffee.animated ? 68 : 140;
        const period = !canAnimate ? 2500 : this.renderer instanceof WebGLPixelRenderer ? interval : 2 * interval;
        nextFrame = Math.min(nextFrame, now + period);
      }
      if (Number.isFinite(nextFrame)) {
        this.roomAnimationTimer = setTimeout(() => {
          this.roomAnimationTimer = 0;
          if (!document.hidden) this.invalidate();
        }, Math.max(12, nextFrame - performance.now()));
      }
    }
  }

  setRenderingSuspended(suspended) {
    if (this.renderingSuspended === suspended) return;
    this.renderingSuspended = suspended;
    if (suspended) {
      this.preparingInitialView?.abort();
      this.renderer.cancelPendingFrame?.();
      cancelAnimationFrame(this.raf);
      this.raf = 0;
      clearTimeout(this.roomAnimationTimer);
      this.roomAnimationTimer = 0;
      return;
    }
    this.resizePending = true;
    this.lastTime = performance.now();
    this.invalidate();
  }

  invalidate() {
    if (this.renderingSuspended || this.preparingInitialView || this.renderer.context?.isContextLost?.()) return;
    if (this.roomAnimationTimer) {
      clearTimeout(this.roomAnimationTimer);
      this.roomAnimationTimer = 0;
    }
    if (!this.raf) this.raf = requestAnimationFrame(this.frame);
  }
}
