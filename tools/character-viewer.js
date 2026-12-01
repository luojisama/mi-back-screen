import * as THREE from "three";
import { GLTFLoader } from "three/addons/loaders/GLTFLoader.js";

const stage = document.getElementById("stage");
const message = document.getElementById("message");
const chinese = navigator.language.startsWith("zh");
const longPressMs = 350;
const touchSlop = 12;
const idleCandidates = [
  "Cafe_Walk", "Normal_Callsign_Random", "Formation_Idle_Random",
  "Victory_End", "Public01", "Public01_Random", "Victory_Start",
  "Victory_End_Random", "Public02", "Normal_Callsign",
];

message.textContent = chinese ? "正在加载模型…" : "Loading model…";

function useTextureColors(model) {
  const materials = new Map();
  const unlit = (source) => {
    if (source.isMeshBasicMaterial) return source;
    if (!materials.has(source)) {
      materials.set(source, new THREE.MeshBasicMaterial({
        color: source.color,
        map: source.map,
        alphaMap: source.alphaMap,
        alphaTest: source.alphaTest,
        transparent: source.transparent,
        opacity: source.opacity,
        depthWrite: source.depthWrite,
        side: source.side,
        vertexColors: source.vertexColors,
      }));
    }
    return materials.get(source);
  };
  model.traverse((node) => {
    if (node.isMesh) node.material = Array.isArray(node.material) ? node.material.map(unlit) : unlit(node.material);
  });
}

async function start() {
  const { scene: model, animations } = await new GLTFLoader().loadAsync("model.glb");
  const clips = new Map(animations.map((clip) => [clip.name, clip]));
  const idleClip = clips.has("Cafe_Idle") ? "Cafe_Idle" : "Formation_Idle";
  const tapClip = clips.has("Cafe_Reaction") ? "Cafe_Reaction" : "Normal_Callsign";
  const liftClip = "Formation_Pickup";
  if (![idleClip, tapClip, liftClip].every((name) => clips.has(name))) {
    throw new Error("Missing interaction animations");
  }
  const variants = idleCandidates.filter((name) => name !== tapClip && clips.has(name)).slice(0, 6);
  useTextureColors(model);

  const renderer = new THREE.WebGLRenderer({ alpha: true, antialias: true });
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  renderer.setClearColor(0, 0);
  const canvas = renderer.domElement;
  canvas.setAttribute("aria-label", chinese ? "互动角色" : "Interactive character");
  stage.prepend(canvas);

  const scene = new THREE.Scene();
  const rig = new THREE.Group();
  const anchor = new THREE.Group();
  scene.add(rig);
  rig.add(anchor);
  anchor.add(model);
  const mixer = new THREE.AnimationMixer(model);
  const camera = new THREE.OrthographicCamera();
  const box = new THREE.Box3();
  const ray = new THREE.Raycaster();
  const ndc = new THREE.Vector2();
  const target = new THREE.Vector3();

  const initialPose = mixer.clipAction(clips.get(idleClip)).play();
  mixer.update(0);
  model.updateWorldMatrix(true, true);
  box.setFromObject(model, true);
  if (box.isEmpty()) throw new Error("Empty model");
  const height = box.max.y - box.min.y;
  const center = box.getCenter(new THREE.Vector3());
  anchor.position.set(-center.x, -box.min.y, -center.z);
  initialPose.stop();
  camera.position.set(.14, height * .72, 4.5);
  camera.lookAt(0, height * .56, 0);

  let active;
  let phase;
  let press;
  let tilt = 0;
  let nextIdle = Infinity;
  let previousVariant;
  let queue = [];
  let lastFrame;
  const fading = new Map();

  function resize() {
    const width = Math.max(1, stage.clientWidth);
    const heightPx = Math.max(1, stage.clientHeight);
    renderer.setSize(width, heightPx, false);
    const aspect = width / heightPx;
    const vertical = height * Math.max(1.37, 1.15 / aspect);
    camera.left = -vertical * aspect / 2;
    camera.right = -camera.left;
    camera.top = vertical / 2;
    camera.bottom = -camera.top;
    camera.near = .01;
    camera.far = 100;
    camera.updateProjectionMatrix();
    renderer.render(scene, camera);
  }

  function play(name, state, loop) {
    const next = mixer.clipAction(clips.get(name));
    fading.delete(next);
    next.reset().setEffectiveWeight(1).setEffectiveTimeScale(1);
    next.setLoop(loop ? THREE.LoopRepeat : THREE.LoopOnce, loop ? Infinity : 1);
    next.clampWhenFinished = true;
    if (active && active !== next) {
      next.crossFadeFrom(active, .18, false);
      fading.set(active, mixer.time + .2);
    }
    next.play();
    active = next;
    phase = state;
    stage.dataset.mode = state;
    stage.dataset.track = name;
  }

  function idle() {
    target.set(0, 0, 0);
    tilt = 0;
    nextIdle = mixer.time + THREE.MathUtils.randFloat(1.2, 2.4);
    play(idleClip, "idle", true);
  }

  function vary() {
    if (phase !== "idle" || press || mixer.time < nextIdle || !variants.length) return;
    if (!queue.length) {
      queue = [...variants];
      for (let index = queue.length - 1; index > 0; index--) {
        const other = THREE.MathUtils.randInt(0, index);
        [queue[index], queue[other]] = [queue[other], queue[index]];
      }
      if (queue.length > 1 && queue.at(-1) === previousVariant) {
        [queue[0], queue[queue.length - 1]] = [queue.at(-1), queue[0]];
      }
    }
    previousVariant = queue.pop();
    play(previousVariant, "variation", false);
  }

  function hitsModel(event) {
    const bounds = canvas.getBoundingClientRect();
    ndc.set(
      (event.clientX - bounds.left) / bounds.width * 2 - 1,
      1 - (event.clientY - bounds.top) / bounds.height * 2,
    );
    ray.setFromCamera(ndc, camera);
    model.updateWorldMatrix(true, true);
    box.setFromObject(model, true).expandByScalar(height * .035);
    return ray.ray.intersectsBox(box);
  }

  canvas.addEventListener("pointerdown", (event) => {
    if (window.characterPlaying === false || press || !event.isPrimary || event.button !== 0 || !hitsModel(event)) return;
    event.preventDefault();
    canvas.setPointerCapture(event.pointerId);
    press = { id: event.pointerId, x: event.clientX, y: event.clientY, time: event.timeStamp, swiped: false };
  });

  canvas.addEventListener("pointermove", (event) => {
    if (press?.id !== event.pointerId || (event.buttons & 1) === 0) return;
    const dx = event.clientX - press.x;
    const dy = event.clientY - press.y;
    if (phase !== "held") {
      if (press.swiped || Math.hypot(dx, dy) < touchSlop) return;
      if (event.timeStamp - press.time < longPressMs) {
        press.swiped = true;
        return;
      }
      play(liftClip, "held", true);
    }
    const unit = (camera.top - camera.bottom) / canvas.clientHeight;
    const side = Math.max(height * .1, camera.right - height * .4);
    target.x = THREE.MathUtils.clamp(dx * unit, -side, side);
    target.y = THREE.MathUtils.clamp(height * .12 - dy * unit, -height * .09, height * .28);
    tilt = THREE.MathUtils.clamp(-dx * .0015, -.16, .16);
  });

  function release(event) {
    if (!press || (event && press.id !== event.pointerId)) return;
    const last = press;
    press = null;
    if (canvas.hasPointerCapture(last.id)) canvas.releasePointerCapture(last.id);
    if (phase === "held") {
      idle();
    } else if (event?.type === "pointerup" && !last.swiped && event.timeStamp - last.time < longPressMs
        && Math.hypot(event.clientX - last.x, event.clientY - last.y) < touchSlop) {
      play(tapClip, "reaction", false);
    }
  }

  for (const type of ["pointerup", "pointercancel", "lostpointercapture"]) canvas.addEventListener(type, release);
  canvas.addEventListener("contextmenu", (event) => event.preventDefault());
  window.addEventListener("blur", () => release());
  mixer.addEventListener("finished", (event) => {
    if (event.action === active) idle();
  });

  function frame(now) {
    const dt = lastFrame === undefined ? 0 : Math.min(.05, (now - lastFrame) / 1000);
    lastFrame = now;
    mixer.update(dt);
    vary();
    for (const [action, end] of fading) {
      if (mixer.time >= end) {
        action.stop();
        fading.delete(action);
      }
    }
    const easing = 1 - Math.exp(-18 * dt);
    rig.position.lerp(target, easing);
    rig.rotation.z = THREE.MathUtils.lerp(rig.rotation.z, tilt, easing);
    renderer.render(scene, camera);
  }

  window.setCharacterPlaying = (playing) => {
    if (!playing) release();
    lastFrame = undefined;
    renderer.setAnimationLoop(playing ? frame : null);
  };
  idle();
  new ResizeObserver(resize).observe(stage);
  resize();
  message.hidden = true;
  window.setCharacterPlaying(window.characterPlaying !== false);
}

start().catch((error) => {
  message.textContent = chinese ? "无法加载 3D 模型" : "The 3D model could not load";
  stage.dataset.mode = "error";
  console.error(error);
});
