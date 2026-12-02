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

function hasBodyMotion(clip) {
  return clip.tracks.some(({ name, values, times }) => {
    if (times.length < 2 || !/\.(?:quaternion|position)$/.test(name) ||
        !/(?:spine|pelvis|upper.?arm|clavicle|thigh|neck|head|hips)/i.test(name)) return false;
    const stride = values.length / times.length;
    return values.some((value, index) => Math.abs(value - values[index % stride]) > .0001);
  });
}

function wideMotion(name) {
  return name && !/^(?:Cafe_|bind$|gesture$)/.test(name);
}

function createActor({ scene: model, animations }, interactive) {
  const clips = new Map(animations.filter((clip) => clip.duration > .03).map((clip) => [clip.name, clip]));
  const names = [...clips.keys()];
  const idleClip = ["Cafe_Idle", "Formation_Idle", "Normal_Idle"].find((name) => clips.has(name))
    ?? names.find((name) => /(?:idle|stand)$/i.test(name));
  const liftClip = clips.has("Formation_Pickup") ? "Formation_Pickup" : names.find((name) => /pickup/i.test(name));
  const tapClips = [...new Set([...tapCandidates.filter((name) => clips.has(name)),
    ...names.filter((name) => /reaction|greet|hello|public|callsign|victory/i.test(name))])]
    .filter((name) => name !== idleClip && name !== liftClip &&
      !/(?:^|_)Interaction(?:_|$)/i.test(name) && hasBodyMotion(clips.get(name)));
  const extraClips = names.filter((name) =>
    /^(?:Exs(?:_?\d+|_Cutin(?:_?\d+(?:_\d+)*)?)?|Normal_Reload)$/i.test(name) && hasBodyMotion(clips.get(name)));
  const nextTap = animationQueue(interactive ? [...tapClips, ...extraClips] : tapClips.slice(0, 8), "Cafe_Reaction");
  const nextReply = animationQueue(tapClips.filter((name) => /reaction|greet|hello|callsign|formation/i.test(name)));
  const cafeReply = tapClips.find((name) => name.startsWith("Cafe_"));
  const variants = [...new Set([
    ...idleCandidates.filter((name) => clips.has(name)),
    ...names.filter((name) => /^(?:Cafe|Formation|Normal)_Idle_(?:Random|\d+)$/i.test(name)),
  ])].filter((name) => name !== idleClip && hasBodyMotion(clips.get(name)));
  const nextVariation = animationQueue(variants);
  const armoredAris = model.getObjectByName("CH0334_Arms_Body") !== undefined;
  useTextureColors(model);

  const slot = new THREE.Group();
  const rig = new THREE.Group();
  const anchor = new THREE.Group();
  slot.add(rig);
  rig.add(anchor);
  anchor.add(model);
  const mixer = new THREE.AnimationMixer(model);
  const box = new THREE.Box3();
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
  slot.scale.setScalar(1 / height);
  initialPose?.stop();

  let active;
  let phase;
  let track;
  let tilt = 0;
  let turn = 0;
  let nextVariationAt = Infinity;
  let gestureStarted = -Infinity;
  let finishedAction;
  const fading = new Map();

  function play(name, state, loop, immediate = false) {
    const next = name ? mixer.clipAction(clips.get(name)) : null;
    if (next) {
      fading.delete(next);
      next.reset().setEffectiveWeight(1).setEffectiveTimeScale(1);
      next.setLoop(loop ? THREE.LoopRepeat : THREE.LoopOnce, loop ? Infinity : 1);
      next.clampWhenFinished = true;
    }
    // Cafe tracks shrink the rifle to zero. Blending into an equipped pose
    // would grow and swing it through the body before the new grip takes over.
    const cut = immediate || (armoredAris && !(track?.startsWith("Cafe_") && name?.startsWith("Cafe_")));
    if (cut) {
      for (const old of fading.keys()) old.stop();
      fading.clear();
      if (active !== next) active?.stop();
    } else if (active && active !== next) {
      if (next) next.crossFadeFrom(active, .18, false);
      else active.fadeOut(.18);
      fading.set(active, mixer.time + .2);
    }
    next?.play();
    active = next;
    if (cut) mixer.update(0);
    phase = state;
    track = name ?? (state === "reaction" ? "gesture" : "bind");
  }

  function scheduleVariation() {
    nextVariationAt = variants.length
      ? mixer.time + THREE.MathUtils.randFloat(idleWaitMinSeconds, idleWaitMaxSeconds)
      : Infinity;
  }

  function idle(immediate = false) {
    gestureStarted = -Infinity;
    target.set(0, 0, 0);
    tilt = 0;
    turn = 0;
    if (immediate) {
      rig.position.set(0, 0, 0);
      rig.rotation.set(0, 0, 0);
    }
    play(idleClip, "idle", true, immediate);
    scheduleVariation();
  }

  function react(name, direction) {
    if (!name) gestureStarted = mixer.time;
    turn = direction * .25;
    play(name, "reaction", false);
  }

  mixer.addEventListener("finished", (event) => {
    if (event.action === active) finishedAction = event.action;
  });
  idle();

  return {
    slot,
    armoredAris,
    width: Math.max(size.x, .65 * size.z) / height,
    get phase() { return phase; },
    get track() { return track; },
    get needsSpace() {
      if (wideMotion(track)) return true;
      for (const action of fading.keys()) if (wideMotion(action.getClip().name)) return true;
      return false;
    },
    idle,
    scheduleVariation,
    hits(ray) {
      box.setFromObject(model, true).expandByScalar(.035);
      return ray.intersectsBox(box);
    },
    drag(dx, dy, unit, edge, travel) {
      if (phase !== "held") {
        gestureStarted = -Infinity;
        turn = 0;
        play(liftClip ?? idleClip, "held", true);
      }
      const left = Math.max(-travel, Math.min(-.10, -edge - slot.position.x + .4));
      const right = Math.min(travel, Math.max(.10, edge - slot.position.x - .4));
      target.x = height * THREE.MathUtils.clamp(dx * unit, left, right);
      target.y = height * THREE.MathUtils.clamp(.12 - dy * unit, -.09, .28);
      tilt = THREE.MathUtils.clamp(-dx * .0015, -.16, .16);
    },
    tap(direction, easeAroundPartner) {
      const name = nextTap();
      react(easeAroundPartner && wideMotion(name) ? cafeReply : name, direction);
    },
    reply(direction, easeAroundPartner) {
      if (phase === "idle" || phase === "variation") {
        react(easeAroundPartner ? cafeReply : nextReply(), direction);
      }
    },
    advance(dt, pressed, easeAroundPartner) {
      mixer.update(dt);
      if (finishedAction) {
        const completed = finishedAction;
        finishedAction = undefined;
        if (active === completed) idle();
      }
      if (phase === "reaction" && !active) {
        const progress = (mixer.time - gestureStarted) / .52;
        if (progress >= 1) idle();
        else target.y = height * .12 * Math.sin(progress * Math.PI);
      }
      if (phase === "idle" && !pressed && mixer.time >= nextVariationAt) {
        const name = nextVariation();
        if (easeAroundPartner && wideMotion(name)) scheduleVariation();
        else play(name, "variation", false);
      }
      for (const [action, end] of fading) {
        if (mixer.time >= end) {
          action.stop();
          fading.delete(action);
        }
      }
      const easing = 1 - Math.exp(-18 * dt);
      rig.position.lerp(target, easing);
      rig.rotation.y = THREE.MathUtils.lerp(rig.rotation.y, turn, easing);
      rig.rotation.z = THREE.MathUtils.lerp(rig.rotation.z, tilt, easing);
    },
  };
}

async function start() {
  const options = new URLSearchParams(location.search);
  const count = Number(options.get("actors")) || 1;
  const loader = new GLTFLoader();
  const actors = await Promise.all(Array.from({ length: count }, async (_, index) =>
    createActor(await loader.loadAsync(index === 0 ? "model.glb" : `model-${index}.glb`),
      options.get("interactive") === "1")));

  const renderer = new THREE.WebGLRenderer({ alpha: true, antialias: false });
  renderer.setClearColor(0, 0);
  const canvas = renderer.domElement;
  canvas.setAttribute("aria-label", chinese ? "互动角色" : "Interactive character");
  stage.prepend(canvas);
  const scene = new THREE.Scene();
  scene.add(...actors.map((actor) => actor.slot));
  const camera = new THREE.OrthographicCamera();
  camera.position.set(.14, .72, 4.5);
  const ray = new THREE.Raycaster();
  const ndc = new THREE.Vector2();
  let lastFrame;
  let nextAmbientFrame = 0;
  let ambientPlayback = false;
  const ambientInterval = 1000 / 30;
  let expanded = false;
  let viewportReady = false;
  let focus = -1;
  let visible = actors;
  let activeActor = actors[0];
  let gearGroup = false;
  let fittedPose = "idle";
  let press;
  let replies = [];
  let time = 0;

  function resize() {
    const width = stage.clientWidth;
    const height = stage.clientHeight;
    viewportReady = width > 1 && height > 1;
    if (!viewportReady) return;
    renderer.setPixelRatio(Math.min(devicePixelRatio, 2, Math.sqrt(1_350_000 / (width * height))));
    renderer.setSize(width, height, false);
    gearGroup = visible.length > 1 && visible.some((actor) => actor.armoredAris);
    fitStage(groupPose());
    renderer.render(scene, camera);
  }

  function groupPose() {
    const wide = gearGroup && visible.find((actor) => actor.needsSpace);
    if (!wide) return "idle";
    if (!wide.armoredAris) return "partner";
    return wide.track === "Exs01" ? "aris-ex" : "aris";
  }

  function partnerNeedsSpace(actor) {
    return gearGroup && visible.some((other) => other !== actor && other.needsSpace);
  }

  function fitStage(pose) {
    fittedPose = pose;
    const aspect = stage.clientWidth / stage.clientHeight;
    let vertical = expanded ? Math.max(1.2, 1.12 * visible[0].width / aspect) : Math.max(1.37, 1.15 / aspect);
    if (visible.length > 1) {
      // Armed poses reach well past the café idle silhouettes of both Aris and Kei.
      const gap = pose !== "idle" ? .72 : gearGroup ? .20 : .06;
      const widths = visible.map((actor) => Math.max(.65, actor.width) + gap);
      const total = widths.reduce((sum, width) => sum + width, 0);
      const offset = pose === "aris-ex" ? .20 : pose === "aris" ? .16 : 0;
      let x = -total / 2 + offset;
      visible.forEach((actor, index) => {
        actor.slot.position.x = x + widths[index] / 2;
        x += widths[index];
      });
      // Aris's EX swings farther left than the regular equipped poses.
      const framedWidth = pose === "aris-ex" ? total + .25 : pose === "idle" ? total + .14 : total - .08;
      vertical = Math.max(1.23, framedWidth / aspect);
    } else {
      visible[0].slot.position.x = 0;
    }
    camera.lookAt(0, expanded ? .52 : .56, 0);
    camera.left = -vertical * aspect / 2;
    camera.right = -camera.left;
    camera.top = vertical / 2;
    camera.bottom = -camera.top;
    camera.near = .01;
    camera.far = 12;
    camera.updateProjectionMatrix();
  }

  function actorAt(event) {
    if (expanded && visible.length === 1) return visible[0];
    const bounds = canvas.getBoundingClientRect();
    ndc.set(
      (event.clientX - bounds.left) / bounds.width * 2 - 1,
      1 - (event.clientY - bounds.top) / bounds.height * 2,
    );
    ray.setFromCamera(ndc, camera);
    const x = ndc.x * camera.right;
    return visible.filter((actor) => actor.hits(ray.ray))
      .sort((a, b) => Math.abs(x - a.slot.position.x) - Math.abs(x - b.slot.position.x))[0];
  }

  canvas.addEventListener("pointerdown", (event) => {
    if (window.characterPlaying === false || press || !event.isPrimary || event.button !== 0) return;
    const actor = actorAt(event);
    if (!actor) return;
    replies = [];
    event.preventDefault();
    canvas.setPointerCapture(event.pointerId);
    press = { actor, id: event.pointerId, x: event.clientX, y: event.clientY, time: event.timeStamp, swiped: false };
  });

  canvas.addEventListener("pointermove", (event) => {
    if (press?.id !== event.pointerId || (event.buttons & 1) === 0) return;
    const dx = event.clientX - press.x;
    const dy = event.clientY - press.y;
    if (press.actor.phase !== "held") {
      if (press.swiped || Math.hypot(dx, dy) < touchSlop) return;
      if (event.timeStamp - press.time < longPressMs) {
        press.swiped = true;
        return;
      }
    }
    const unit = (camera.top - camera.bottom) / canvas.clientHeight;
    activeActor = press.actor;
    if (gearGroup && activeActor.phase !== "held") {
      for (const other of visible) if (other !== activeActor && other.needsSpace) other.idle(true);
    }
    activeActor.drag(dx, dy, unit, camera.right, gearGroup ? .10 : Infinity);
  });

  function release(event) {
    if (!press || (event && press.id !== event.pointerId)) return;
    const last = press;
    press = null;
    if (canvas.hasPointerCapture(last.id)) canvas.releasePointerCapture(last.id);
    const actor = last.actor;
    if (actor.phase === "held") {
      actor.idle();
    } else if (event?.type === "pointerup" && !last.swiped && event.timeStamp - last.time < longPressMs
        && Math.hypot(event.clientX - last.x, event.clientY - last.y) < touchSlop) {
      activeActor = actor;
      actor.tap(visible.length > 1 ? -Math.sign(actor.slot.position.x) : 0, partnerNeedsSpace(actor));
      replies = visible.filter((other) => other !== actor).map((other, index) => ({
        actor: other,
        direction: Math.sign(actor.slot.position.x - other.slot.position.x),
        at: time + .32 + index * .20,
      }));
    } else if (actor.phase === "idle") {
      actor.scheduleVariation();
    }
  }

  for (const type of ["pointerup", "pointercancel", "lostpointercapture"]) canvas.addEventListener(type, release);
  canvas.addEventListener("contextmenu", (event) => event.preventDefault());
  window.addEventListener("blur", () => release());

  function describe() {
    if (stage.dataset.mode !== activeActor.phase) stage.dataset.mode = activeActor.phase;
    if (stage.dataset.track !== activeActor.track) stage.dataset.track = activeActor.track;
  }

  function frame(now, maxStep = .05) {
    if (!viewportReady) return;
    const dt = lastFrame === undefined ? 0 : THREE.MathUtils.clamp((now - lastFrame) / 1000, 0, maxStep);
    lastFrame = now;
    time += dt;
    while (replies.length && replies[0].at <= time) {
      const reply = replies.shift();
      reply.actor.reply(reply.direction, gearGroup);
    }
    for (const actor of visible) actor.advance(dt, press?.actor === actor, partnerNeedsSpace(actor));
    const pose = groupPose();
    if (pose !== fittedPose) fitStage(pose);
    describe();
    renderer.render(scene, camera);
  }

  function ambientFrame(now) {
    if (!viewportReady || now + 0.75 < nextAmbientFrame) return false;
    // Keep the cadence across small VSync variations. Start fresh after a missed frame.
    nextAmbientFrame = nextAmbientFrame > 0 && now - nextAmbientFrame < ambientInterval
      ? nextAmbientFrame + ambientInterval
      : now + ambientInterval;
    frame(now, 2 * ambientInterval / 1000);
    return true;
  }

  window.setCharacterPlaying = (playing, ambient = false) => {
    if (!playing) {
      release();
      replies = [];
    }
    ambientPlayback = !playing && ambient;
    lastFrame = undefined;
    nextAmbientFrame = 0;
    renderer.setAnimationLoop(playing ? (now) => frame(now) : ambientPlayback ? ambientFrame : null);
  };
  window.cycleCharacterFocus = (direction) => {
    if (actors.length < 2 || !expanded) return;
    release();
    replies = [];
    const pages = actors.length + 1;
    focus = ((focus + 1 + direction + pages) % pages) - 1;
    visible = focus === -1 ? actors : [actors[focus]];
    actors.forEach((actor) => { actor.slot.visible = visible.includes(actor); });
    activeActor = visible[0];
    stage.dataset.focus = String(focus);
    describe();
    resize();
  };
  window.setCharacterExpanded = (value) => {
    expanded = value;
    stage.dataset.expanded = String(value);
    resize();
  };
  window.drawAmbientCharacter = () => {
    const now = performance.now();
    // Android can stop delivering VSync to the WebView in a suspended display state.
    if (!ambientPlayback || (lastFrame !== undefined && now - lastFrame < 45)) return false;
    return ambientFrame(now);
  };
  canvas.addEventListener("webglcontextlost", () => {
    message.textContent = chinese ? "模型渲染中断" : "Model rendering stopped";
    message.hidden = retry.hidden = false;
  });
  canvas.addEventListener("webglcontextrestored", () => {
    message.hidden = retry.hidden = true;
    resize();
  });
  stage.dataset.members = String(actors.length);
  stage.dataset.focus = String(focus);
  describe();
  new ResizeObserver(resize).observe(stage);
  window.setCharacterExpanded(window.characterExpanded === true);
  message.hidden = true;
  window.setCharacterPlaying(window.characterPlaying !== false, window.characterAmbient === true);
}

start().catch((error) => {
  message.textContent = chinese ? "无法加载 3D 模型" : "The 3D model could not load";
  retry.hidden = false;
  stage.dataset.mode = "error";
  console.error(error);
});
