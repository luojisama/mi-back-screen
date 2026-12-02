import * as THREE from "three";
import { GLTFLoader } from "three/addons/loaders/GLTFLoader.js";

const stage = document.getElementById("stage");
const message = document.getElementById("message");
const retry = document.getElementById("retry");
const chinese = navigator.language.startsWith("zh");
const longPressMs = 350;
const touchSlop = 12;
const idleWaitMinSeconds = 12;
const idleWaitMaxSeconds = 28;
const idleCandidates = [
  "Cafe_Walk", "Formation_Idle_Random", "Normal_Callsign_Random",
  "Public01", "Public01_Random", "Public02", "Public02_Random",
];
const tapCandidates = [
  "Cafe_Reaction", "Public01", "Public01_Random", "Normal_Callsign",
  "Victory_Start", "Victory_Start_Random", "Public02", "Formation_Idle_Random",
  "Normal_Callsign_Random", "Victory_End",
];

function animationQueue(names, first) {
  let queue = [];
  let previous;
  return () => {
    if (!queue.length) {
      queue = [...names];
      for (let index = queue.length - 1; index > 0; index--) {
        const other = THREE.MathUtils.randInt(0, index);
        [queue[index], queue[other]] = [queue[other], queue[index]];
      }
      const preferred = previous === undefined ? queue.indexOf(first) : -1;
      if (preferred >= 0) {
        [queue[preferred], queue[queue.length - 1]] = [queue.at(-1), queue[preferred]];
      } else if (queue.length > 1 && queue.at(-1) === previous) {
        [queue[0], queue[queue.length - 1]] = [queue.at(-1), queue[0]];
      }
    }
    previous = queue.pop();
    return previous;
  };
}

message.textContent = chinese ? "正在加载模型…" : "Loading model…";
retry.textContent = chinese ? "重试" : "Retry";
retry.addEventListener("click", () => location.reload());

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
  const clips = new Map(animations.filter((clip) => clip.duration > .03).map((clip) => [clip.name, clip]));
  const names = [...clips.keys()];
  const idleClip = ["Cafe_Idle", "Formation_Idle", "Normal_Idle"].find((name) => clips.has(name))
    ?? names.find((name) => /(?:idle|stand)$/i.test(name));
  const liftClip = clips.has("Formation_Pickup") ? "Formation_Pickup" : names.find((name) => /pickup/i.test(name));
  const tapClips = [...new Set([...tapCandidates.filter((name) => clips.has(name)),
    ...names.filter((name) => /reaction|greet|hello|public|callsign|victory/i.test(name))])]
    .filter((name) => name !== idleClip && name !== liftClip);
  if (!tapClips.length) tapClips.push(...names.filter((name) => name !== idleClip && name !== liftClip));
  const nextTap = animationQueue(tapClips.slice(0, 8), "Cafe_Reaction");
  const variants = [...new Set([
    ...idleCandidates.filter((name) => clips.has(name)),
    ...names.filter((name) => /^(?:Cafe|Formation|Normal)_Idle_(?:Random|\d+)$/i.test(name)),
  ])].filter((name) => name !== idleClip);
  const nextVariation = animationQueue(variants);
  useTextureColors(model);

  const renderer = new THREE.WebGLRenderer({ alpha: true, antialias: false });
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

  const initialPose = idleClip ? mixer.clipAction(clips.get(idleClip)).play() : null;
  mixer.update(0);
  model.updateWorldMatrix(true, true);
  box.setFromObject(model, true);
  if (box.isEmpty()) throw new Error("Empty model");
  const size = box.getSize(new THREE.Vector3());
  const height = Math.max(size.y, .6 * size.x, .6 * size.z, .01);
  const center = box.getCenter(new THREE.Vector3());
  anchor.position.set(-center.x, -box.min.y, -center.z);
  initialPose?.stop();
  camera.position.set(.14 * height, height * .72, 4.5 * height);
  camera.lookAt(0, height * .56, 0);

  let active;
  let phase;
  let press;
  let tilt = 0;
  let nextVariationAt = Infinity;
  let gestureStarted = -Infinity;
  let lastFrame;
  let expanded = false;
  let viewportReady = false;
  const fading = new Map();

  function resize() {
    const width = stage.clientWidth;
    const heightPx = stage.clientHeight;
    viewportReady = width > 1 && heightPx > 1;
    if (!viewportReady) return;
    renderer.setPixelRatio(Math.min(devicePixelRatio, 2, Math.sqrt(1_350_000 / (width * heightPx))));
    renderer.setSize(width, heightPx, false);
    const aspect = width / heightPx;
    const vertical = expanded
      ? Math.max(1.2 * height, 1.12 * Math.max(size.x, .65 * size.z) / aspect)
      : height * Math.max(1.37, 1.15 / aspect);
    camera.lookAt(0, height * (expanded ? .52 : .56), 0);
    camera.left = -vertical * aspect / 2;
    camera.right = -camera.left;
    camera.top = vertical / 2;
    camera.bottom = -camera.top;
    camera.near = height * .01;
    camera.far = height * 12;
    camera.updateProjectionMatrix();
    renderer.render(scene, camera);
  }

  function play(name, state, loop) {
    const next = name ? mixer.clipAction(clips.get(name)) : null;
    if (next) {
      fading.delete(next);
      next.reset().setEffectiveWeight(1).setEffectiveTimeScale(1);
      next.setLoop(loop ? THREE.LoopRepeat : THREE.LoopOnce, loop ? Infinity : 1);
      next.clampWhenFinished = true;
    }
    if (active && active !== next) {
      if (next) next.crossFadeFrom(active, .18, false);
      else active.fadeOut(.18);
      fading.set(active, mixer.time + .2);
    }
    next?.play();
    active = next;
    phase = state;
    stage.dataset.mode = state;
    stage.dataset.track = name ?? (state === "reaction" ? "gesture" : "bind");
  }

  function scheduleVariation() {
    nextVariationAt = variants.length
      ? mixer.time + THREE.MathUtils.randFloat(idleWaitMinSeconds, idleWaitMaxSeconds)
      : Infinity;
  }

  function idle() {
    gestureStarted = -Infinity;
    target.set(0, 0, 0);
    tilt = 0;
    play(idleClip, "idle", true);
    scheduleVariation();
  }

  function vary() {
    if (phase !== "idle" || press || mixer.time < nextVariationAt) return;
    play(nextVariation(), "variation", false);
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
    if (window.characterPlaying === false || press || !event.isPrimary || event.button !== 0 ||
        (!expanded && !hitsModel(event))) return;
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
      gestureStarted = -Infinity;
      play(liftClip ?? idleClip, "held", true);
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
      const name = nextTap();
      if (!name) gestureStarted = mixer.time;
      play(name, "reaction", false);
    } else if (phase === "idle") {
      scheduleVariation();
    }
  }

  for (const type of ["pointerup", "pointercancel", "lostpointercapture"]) canvas.addEventListener(type, release);
  canvas.addEventListener("contextmenu", (event) => event.preventDefault());
  window.addEventListener("blur", () => release());
  mixer.addEventListener("finished", (event) => {
    if (event.action === active) idle();
  });

  function frame(now, maxStep = .05) {
    if (!viewportReady) return;
    const dt = lastFrame === undefined ? 0 : Math.min(maxStep, (now - lastFrame) / 1000);
    lastFrame = now;
    mixer.update(dt);
    if (phase === "reaction" && !active) {
      const progress = (mixer.time - gestureStarted) / .52;
      if (progress >= 1) idle();
      else target.y = height * .12 * Math.sin(progress * Math.PI);
    }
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
    renderer.setAnimationLoop(playing ? (time) => frame(time) : null);
  };
  window.setCharacterExpanded = (value) => {
    expanded = value;
    stage.dataset.expanded = String(value);
    resize();
  };
  window.drawAmbientCharacter = () => {
    if (window.characterPlaying === false) frame(performance.now(), .25);
  };
  canvas.addEventListener("webglcontextlost", () => {
    message.textContent = chinese ? "模型渲染中断" : "Model rendering stopped";
    message.hidden = retry.hidden = false;
  });
  canvas.addEventListener("webglcontextrestored", () => {
    message.hidden = retry.hidden = true;
    resize();
  });
  idle();
  new ResizeObserver(resize).observe(stage);
  window.setCharacterExpanded(window.characterExpanded === true);
  message.hidden = true;
  window.setCharacterPlaying(window.characterPlaying !== false);
}

start().catch((error) => {
  message.textContent = chinese ? "无法加载 3D 模型" : "The 3D model could not load";
  retry.hidden = false;
  stage.dataset.mode = "error";
  console.error(error);
});
