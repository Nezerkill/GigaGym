/* GigaGym Offline 3D Technique Engine v2
 * Sculpted anatomical ecorche 3D mannequin + Analytic 2-Bone IK + Muscle Highlighting + Mistake Simulator
 */
(function () {
  "use strict";

  var THREE = window.THREE;
  if (!THREE) {
    reportError("Three.js failed to load");
    return;
  }

  function reportError(msg) {
    var fb = document.getElementById("fallback");
    if (fb) fb.style.display = "flex";
    try {
      if (window.AndroidBridge && window.AndroidBridge.onError) {
        window.AndroidBridge.onError(String(msg));
      }
    } catch (_) {}
  }

  // ------------------------------------------------------------------ Math & helpers
  var V3 = THREE.Vector3;
  var Q4 = THREE.Quaternion;
  var UP = new V3(0, 1, 0);
  var FWD = new V3(0, 0, 1);

  function clamp(v, lo, hi) { return v < lo ? lo : (v > hi ? hi : v); }
  function lerp(a, b, t) { return a + (b - a) * t; }
  function smoothstep(t) { t = clamp(t, 0, 1); return t * t * (3 - 2 * t); }
  function easeInOut(t) {
    t = clamp(t, 0, 1);
    return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
  }
  function v3(arr) { return new V3(arr[0], arr[1], arr[2]); }
  function lerpV3(a, b, t) {
    return [lerp(a[0], b[0], t), lerp(a[1], b[1], t), lerp(a[2], b[2], t)];
  }
  function deg(d) { return d * Math.PI / 180; }

  /** Analytic 2-bone IK in 3D without flipping or overstretching. */
  function solveTwoBoneIK(root, target, L1, L2, poleHint) {
    var diff = new V3().subVectors(target, root);
    var dist = diff.length();
    var minDist = Math.abs(L1 - L2) + 0.005;
    var maxDist = L1 + L2 - 0.003;
    var dir = dist > 1e-5 ? diff.clone().divideScalar(dist) : new V3(0, -1, 0);
    var clampedDist = clamp(dist, minDist, maxDist);
    var endPos = root.clone().addScaledVector(dir, clampedDist);

    var cosA = clamp((L1 * L1 + clampedDist * clampedDist - L2 * L2) / (2 * L1 * clampedDist), -1, 1);
    var sinA = Math.sqrt(Math.max(0, 1 - cosA * cosA));

    var pole = poleHint.clone().sub(root);
    pole.addScaledVector(dir, -pole.dot(dir));
    if (pole.lengthSq() < 1e-6) {
      pole.set(0, 0, 1);
      pole.addScaledVector(dir, -pole.dot(dir));
      if (pole.lengthSq() < 1e-6) pole.set(1, 0, 0);
    }
    pole.normalize();

    var mid = root.clone()
      .addScaledVector(dir, L1 * cosA)
      .addScaledVector(pole, L1 * sinA);

    return { mid: mid, end: endPos };
  }

  function orientSegment(obj, a, b, forwardHint) {
    var yAxis = new V3().subVectors(b, a);
    var len = yAxis.length();
    if (len < 1e-5) return;
    yAxis.divideScalar(len);
    var zAxis = forwardHint ? forwardHint.clone() : new V3(0, 0, 1);
    zAxis.addScaledVector(yAxis, -zAxis.dot(yAxis));
    if (zAxis.lengthSq() < 1e-6) {
      zAxis.set(1, 0, 0);
      zAxis.addScaledVector(yAxis, -zAxis.dot(yAxis));
    }
    zAxis.normalize();
    var xAxis = new V3().crossVectors(yAxis, zAxis).normalize();
    zAxis.crossVectors(xAxis, yAxis).normalize();

    var m = new THREE.Matrix4().makeBasis(xAxis, yAxis, zAxis);
    obj.position.copy(a);
    obj.quaternion.setFromRotationMatrix(m);
  }

  // ------------------------------------------------------------------ Anatomical Muscle Fiber Texture
  function createMuscleFiberTexture() {
    var c = document.createElement("canvas");
    c.width = 256;
    c.height = 256;
    var ctx = c.getContext("2d");
    ctx.fillStyle = "#e2e6e6";
    ctx.fillRect(0, 0, 256, 256);

    // Clear anatomical fiber striations with soft shading
    for (var x = 0; x < 256; x += 6) {
      var shade = 205 + Math.round(Math.sin(x * 0.52) * 16);
      ctx.fillStyle = "rgb(" + shade + "," + shade + "," + (shade + 2) + ")";
      ctx.fillRect(x, 0, 3, 256);
    }
    var grad = ctx.createLinearGradient(0, 0, 0, 256);
    grad.addColorStop(0.0, "rgba(85,92,96,0.24)");
    grad.addColorStop(0.22, "rgba(255,255,255,0.05)");
    grad.addColorStop(0.50, "rgba(255,255,255,0.10)");
    grad.addColorStop(0.78, "rgba(255,255,255,0.05)");
    grad.addColorStop(1.0, "rgba(85,92,96,0.24)");
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, 256, 256);

    var tex = new THREE.CanvasTexture(c);
    tex.wrapS = THREE.RepeatWrapping;
    tex.wrapT = THREE.RepeatWrapping;
    return tex;
  }

  // ------------------------------------------------------------------ Theme & Materials
  var theme = {
    isDark: true,
    bg: "#141516",
    floor: "#111213",
    grid: "#262b2a",
    body: "#889194",
    joint: "#7c8588",
    accentPrimary: "#d94b2b",
    accentSecondary: "#cf8438",
    errorColor: "#e53935",
    metal: "#aeb6b4",
    metalFrame: "#8c9593",
    metalDark: "#323738",
    pad: "#232728",
    plate: "#202325",
    plateRim: "#3c4244",
    cable: "#c8d0ce"
  };

  var bodyMat, jointMat, headMat, detailMat, shoeMat;
  var metalMat, frameMat, metalDarkMat, padMat, plateMat, plateRimMat, cableMat, floorMat;
  var fiberTex;
  var muscleMats = {};
  var MUSCLE_KEYS = [
    "quads", "hamstrings", "glutes", "calves",
    "chest", "lats", "upper_back", "lower_back", "traps",
    "front_delts", "side_delts", "rear_delts",
    "biceps", "triceps", "forearms",
    "abs", "obliques"
  ];

  function createMaterials() {
    fiberTex = createMuscleFiberTexture();

    bodyMat = new THREE.MeshStandardMaterial({
      color: theme.body,
      map: fiberTex,
      bumpMap: fiberTex,
      bumpScale: 0.0045,
      roughness: 0.64,
      metalness: 0.06
    });
    jointMat = new THREE.MeshStandardMaterial({
      color: theme.joint,
      roughness: 0.68,
      metalness: 0.05
    });
    headMat = new THREE.MeshStandardMaterial({
      color: theme.body,
      roughness: 0.56,
      metalness: 0.05
    });
    detailMat = new THREE.MeshStandardMaterial({
      color: "#737c7f",
      roughness: 0.62,
      metalness: 0.06
    });
    shoeMat = new THREE.MeshStandardMaterial({
      color: theme.joint,
      roughness: 0.68,
      metalness: 0.04
    });

    metalMat = new THREE.MeshStandardMaterial({ color: theme.metal, roughness: 0.28, metalness: 0.82 });
    frameMat = new THREE.MeshStandardMaterial({ color: theme.metalFrame, roughness: 0.45, metalness: 0.52 });
    metalDarkMat = new THREE.MeshStandardMaterial({ color: theme.metalDark, roughness: 0.50, metalness: 0.48 });
    padMat = new THREE.MeshStandardMaterial({ color: theme.pad, roughness: 0.84, metalness: 0.04 });
    plateMat = new THREE.MeshStandardMaterial({ color: theme.plate, roughness: 0.55, metalness: 0.35 });
    plateRimMat = new THREE.MeshStandardMaterial({ color: theme.plateRim, roughness: 0.42, metalness: 0.40 });
    cableMat = new THREE.MeshStandardMaterial({ color: theme.cable, roughness: 0.34, metalness: 0.66 });
    floorMat = new THREE.MeshStandardMaterial({ color: theme.floor, roughness: 0.98, metalness: 0.0 });

    MUSCLE_KEYS.forEach(function (k) {
      muscleMats[k] = new THREE.MeshStandardMaterial({
        color: theme.body,
        map: fiberTex,
        bumpMap: fiberTex,
        bumpScale: 0.0065,
        emissive: 0x000000,
        emissiveIntensity: 0.0,
        roughness: 0.54,
        metalness: 0.06
      });
    });
  }

  var activePrimary = [];
  var activeSecondary = [];
  var activeMistake = null; // null or { id, highlightMuscles, modify }
  var showMuscles = true;

  function applyThemeColors() {
    if (!renderer) return;
    scene.background = new THREE.Color(theme.bg);
    if (scene.fog) scene.fog.color.set(theme.bg);
    floorMat.color.set(theme.floor);
    bodyMat.color.set(theme.body);
    jointMat.color.set(theme.joint);
    headMat.color.set(theme.body);
    shoeMat.color.set(theme.joint);
    detailMat.color.set(theme.isDark ? "#9aa3a1" : "#6c7673");
    metalMat.color.set(theme.metal);
    frameMat.color.set(theme.isDark ? "#b2bbb8" : "#76827e");
    metalDarkMat.color.set(theme.isDark ? "#3b4242" : "#4b5552");
    padMat.color.set(theme.isDark ? "#2a2f2f" : "#3a4240");
    plateMat.color.set(theme.isDark ? "#202324" : "#2f3534");
    plateRimMat.color.set(theme.isDark ? "#4a5151" : "#5a6462");
    if (floorRingMat) floorRingMat.color.set(theme.grid);
    updateMuscleColors(0.5);
  }

  function updateMuscleColors(activation) {
    var baseCol = new THREE.Color(theme.body);
    var primCol = new THREE.Color(theme.accentPrimary);
    var secCol = new THREE.Color(theme.accentSecondary);
    var errCol = new THREE.Color(theme.errorColor);
    var pulse = 0.14 + 0.22 * clamp(activation, 0, 1);
    var errMuscles = (activeMistake && activeMistake.highlightMuscles) || [];

    MUSCLE_KEYS.forEach(function (k) {
      var mat = muscleMats[k];
      if (!mat) return;
      if (errMuscles.indexOf(k) !== -1) {
        mat.color.copy(errCol);
        mat.emissive.copy(errCol);
        mat.emissiveIntensity = 0.22 + 0.26 * clamp(activation, 0, 1);
      } else if (showMuscles && activePrimary.indexOf(k) !== -1) {
        // Rich saturated albedo so ACES tone mapping keeps vivid red-coral muscle shading
        mat.color.copy(baseCol).lerp(primCol, 0.94);
        mat.emissive.copy(primCol);
        mat.emissiveIntensity = theme.isDark ? pulse : pulse * 0.45;
      } else if (showMuscles && activeSecondary.indexOf(k) !== -1) {
        mat.color.copy(baseCol).lerp(secCol, 0.74);
        mat.emissive.copy(secCol);
        mat.emissiveIntensity = theme.isDark ? pulse * 0.35 : pulse * 0.18;
      } else {
        mat.color.copy(baseCol);
        mat.emissive.setHex(0x000000);
        mat.emissiveIntensity = 0.0;
      }
    });
  }

  // ------------------------------------------------------------------ Scene & Studio Lighting
  var canvas = document.getElementById("stage");
  var renderer, scene, camera;
  var floorRingMat;

  var captureMode = typeof window !== "undefined" && window.location && window.location.search.indexOf("capture=1") !== -1;
  try {
    renderer = new THREE.WebGLRenderer({
      canvas: canvas,
      antialias: true,
      alpha: false,
      preserveDrawingBuffer: captureMode,
      powerPreference: "high-performance"
    });
  } catch (e1) {
    try {
      renderer = new THREE.WebGLRenderer({
        canvas: canvas,
        antialias: false,
        alpha: false,
        preserveDrawingBuffer: captureMode
      });
    } catch (e2) {
      reportError("WebGL unavailable: " + (e2 && e2.message ? e2.message : e1.message));
      return;
    }
  }
  canvas.addEventListener("webglcontextlost", function (ev) {
    ev.preventDefault();
  }, false);

  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFSoftShadowMap;
  renderer.outputEncoding = THREE.sRGBEncoding;
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.05;

  scene = new THREE.Scene();
  scene.background = new THREE.Color(theme.bg);
  scene.fog = new THREE.Fog(theme.bg, 8.0, 17.0);

  camera = new THREE.PerspectiveCamera(35, 1, 0.1, 40);

  createMaterials();

  // Balanced studio lighting — rich sculpting shadows without blowing out highlights
  var hemiLight = new THREE.HemisphereLight(0xdde4e2, 0x181c1c, 0.50);
  hemiLight.position.set(0, 5, 0);
  scene.add(hemiLight);

  var keyLight = new THREE.DirectionalLight(0xfff9f0, 0.96);
  keyLight.position.set(3.0, 4.8, 3.0);
  keyLight.castShadow = true;
  keyLight.shadow.mapSize.width = 1024;
  keyLight.shadow.mapSize.height = 1024;
  keyLight.shadow.camera.near = 0.5;
  keyLight.shadow.camera.far = 14;
  var sBound = 2.4;
  keyLight.shadow.camera.left = -sBound;
  keyLight.shadow.camera.right = sBound;
  keyLight.shadow.camera.top = sBound;
  keyLight.shadow.camera.bottom = -sBound;
  keyLight.shadow.bias = -0.0005;
  scene.add(keyLight);

  var rimLight = new THREE.DirectionalLight(0xb8d4e8, 0.48);
  rimLight.position.set(-3.0, 3.4, -2.8);
  scene.add(rimLight);

  var fillLight = new THREE.DirectionalLight(0xd0dad8, 0.24);
  fillLight.position.set(-2.4, 1.5, 2.6);
  scene.add(fillLight);

  // Subtle dark studio floor blended into background
  var floorMesh = new THREE.Mesh(new THREE.CircleGeometry(7.5, 64), floorMat);
  floorMesh.rotation.x = -Math.PI / 2;
  floorMesh.receiveShadow = true;
  scene.add(floorMesh);

  floorRingMat = new THREE.MeshBasicMaterial({ color: theme.grid, transparent: true, opacity: 0.22 });
  var ring1 = new THREE.Mesh(new THREE.RingGeometry(0.95, 0.962, 64), floorRingMat);
  ring1.rotation.x = -Math.PI / 2;
  ring1.position.y = 0.002;
  scene.add(ring1);

  // ------------------------------------------------------------------ Sculpted Ecorche 3D Athlete Rig
  var PROPS = {
    hipHalfW: 0.105,
    shoulderHalfW: 0.210,
    thighLen: 0.43,
    shinLen: 0.42,
    upperArmLen: 0.30,
    forearmLen: 0.27,
    abdomenLen: 0.23,
    chestLen: 0.26,
    ankleH: 0.08
  };

  function makeShadowMesh(geo, mat) {
    var m = new THREE.Mesh(geo, mat);
    m.castShadow = true;
    m.receiveShadow = true;
    return m;
  }

  function addScaledPart(parent, geo, mat, pos, scale, rot) {
    var m = makeShadowMesh(geo, mat);
    if (pos) m.position.set(pos[0], pos[1], pos[2]);
    if (scale) m.scale.set(scale[0], scale[1], scale[2]);
    if (rot) m.rotation.set(rot[0], rot[1], rot[2]);
    parent.add(m);
    return m;
  }

  function latheProfile(points, segments) {
    var vecs = points.map(function (p) { return new THREE.Vector2(p[0], p[1]); });
    return new THREE.LatheGeometry(vecs, segments || 18);
  }

  var rig = {};
  var athleteRoot = new THREE.Group();
  scene.add(athleteRoot);

  // --- Pelvis & Glutes (seamless overlap into abdomen and thighs) ---
  rig.pelvis = new THREE.Group();
  athleteRoot.add(rig.pelvis);

  addScaledPart(rig.pelvis, new THREE.SphereGeometry(0.145, 22, 16), bodyMat, [0, 0.015, 0.0], [1.14, 0.90, 0.80]);
  // Hip joint capsules filling transition into thighs (eliminates thigh-pelvis gaps)
  addScaledPart(rig.pelvis, new THREE.SphereGeometry(0.088, 16, 12), bodyMat, [PROPS.hipHalfW, -0.032, 0.0], [0.95, 0.95, 0.92]);
  addScaledPart(rig.pelvis, new THREE.SphereGeometry(0.088, 16, 12), bodyMat, [-PROPS.hipHalfW, -0.032, 0.0], [0.95, 0.95, 0.92]);
  // Sculpted glutes
  addScaledPart(rig.pelvis, new THREE.SphereGeometry(0.100, 18, 14), muscleMats.glutes, [0.068, -0.025, -0.056], [0.96, 1.08, 0.86]);
  addScaledPart(rig.pelvis, new THREE.SphereGeometry(0.100, 18, 14), muscleMats.glutes, [-0.068, -0.025, -0.056], [0.96, 1.08, 0.86]);

  // --- Lower Torso (Abdomen, smooth Abs, Obliques, Lower Back — overlaps both pelvis & chest!) ---
  rig.abdomen = new THREE.Group();
  rig.abdomen.position.set(0, 0.06, 0);
  rig.pelvis.add(rig.abdomen);

  var abdLathe = latheProfile([
    [0.001, -0.06], [0.105, -0.04], [0.130, 0.0], [0.124, 0.08],
    [0.132, 0.17], [0.146, PROPS.abdomenLen], [0.138, PROPS.abdomenLen + 0.045], [0.001, PROPS.abdomenLen + 0.065]
  ], 20);
  addScaledPart(rig.abdomen, abdLathe, bodyMat, [0, 0, 0], [1.06, 1.0, 0.76]);

  // Sculpted rectus abdominis (defined athletic plates proud of abdomen surface)
  [0.055, 0.125, 0.195].forEach(function (yOff, idx) {
    var r = idx === 0 ? 0.038 : 0.044;
    [-1, 1].forEach(function (side) {
      addScaledPart(rig.abdomen, new THREE.SphereGeometry(r, 14, 12), muscleMats.abs,
        [side * 0.042, yOff, 0.088], [0.98, 0.78, 0.34]);
    });
  });
  // Obliques (defined side flanks)
  [-1, 1].forEach(function (side) {
    addScaledPart(rig.abdomen, new THREE.CapsuleGeometry(0.044, 0.13, 8, 12), muscleMats.obliques,
      [side * 0.120, 0.12, 0.014], [0.72, 1.0, 0.88], [0, 0, -side * 0.08]);
  });
  // Erector spinae (lower back)
  [-1, 1].forEach(function (side) {
    addScaledPart(rig.abdomen, new THREE.CapsuleGeometry(0.046, 0.15, 8, 12), muscleMats.lower_back,
      [side * 0.046, 0.12, -0.074], [0.94, 1.0, 0.66]);
  });

  // --- Upper Torso (closed LatheGeometry overlapping abdomen by 5cm so spine bend never splits!) ---
  rig.chest = new THREE.Group();
  rig.chest.position.set(0, PROPS.abdomenLen, 0);
  rig.abdomen.add(rig.chest);

  // Waist-ribcage seamless bridge sphere
  addScaledPart(rig.chest, new THREE.SphereGeometry(0.144, 18, 14), bodyMat, [0, 0.0, 0.0], [1.06, 0.68, 0.76]);

  var chestLathe = latheProfile([
    [0.001, -0.065], [0.120, -0.045], [0.142, 0.0], [0.164, 0.09],
    [0.180, 0.19], [0.164, PROPS.chestLen], [0.095, PROPS.chestLen + 0.032], [0.001, PROPS.chestLen + 0.045]
  ], 22);
  addScaledPart(rig.chest, chestLathe, bodyMat, [0, 0, 0], [1.06, 1.0, 0.64]);

  // Defined anatomical Pec Major plates (clearly proud of ribcage so chest highlight pops!)
  [-1, 1].forEach(function (side) {
    addScaledPart(rig.chest, new THREE.SphereGeometry(0.104, 20, 14), muscleMats.chest,
      [side * 0.088, 0.162, 0.082], [1.14, 0.78, 0.48], [deg(-6), side * 0.16, 0]);
  });

  // Lats (clearly visible V-taper side-back muscles)
  [-1, 1].forEach(function (side) {
    addScaledPart(rig.chest, new THREE.SphereGeometry(0.098, 16, 12), muscleMats.lats,
      [side * 0.148, 0.115, -0.032], [0.68, 1.46, 0.86], [0, 0, -side * 0.22]);
  });

  // Upper back (scapula / rhomboids / mid traps)
  [-1, 1].forEach(function (side) {
    addScaledPart(rig.chest, new THREE.SphereGeometry(0.092, 16, 12), muscleMats.upper_back,
      [side * 0.070, 0.172, -0.076], [1.02, 1.05, 0.54]);
  });

  // --- Shoulder Girdle & Traps ---
  rig.shoulderGirdle = new THREE.Group();
  rig.shoulderGirdle.position.set(0, PROPS.chestLen - 0.03, 0);
  rig.chest.add(rig.shoulderGirdle);

  [-1, 1].forEach(function (side) {
    addScaledPart(rig.shoulderGirdle, new THREE.CapsuleGeometry(0.048, 0.12, 8, 12), muscleMats.traps,
      [side * 0.090, 0.042, -0.020], [1.0, 1.0, 0.86], [0, 0, side * 1.18]);
  });

  function buildShoulderAnchor(side) {
    var g = new THREE.Group();
    g.position.set(side * PROPS.shoulderHalfW, 0.0, 0.0);
    rig.shoulderGirdle.add(g);
    // Cohesive 3-head deltoid cap (each head clearly visible when active)
    addScaledPart(g, new THREE.SphereGeometry(0.064, 18, 14), muscleMats.side_delts, [side * 0.012, 0.0, 0.0], [0.94, 1.14, 0.90]);
    addScaledPart(g, new THREE.SphereGeometry(0.056, 14, 12), muscleMats.front_delts, [side * 0.002, 0.0, 0.030], [0.94, 1.06, 0.78]);
    addScaledPart(g, new THREE.SphereGeometry(0.056, 14, 12), muscleMats.rear_delts, [side * 0.002, 0.0, -0.030], [0.94, 1.06, 0.78]);
    return g;
  }
  rig.shoulderL = buildShoulderAnchor(1);
  rig.shoulderR = buildShoulderAnchor(-1);

  // --- Sculpted Neck & Smooth Anatomical Head (overlaps into chest & head) ---
  rig.headGroup = new THREE.Group();
  rig.headGroup.position.set(0, PROPS.chestLen + 0.01, 0.0);
  rig.chest.add(rig.headGroup);
  addScaledPart(rig.headGroup, new THREE.CylinderGeometry(0.048, 0.060, 0.15, 18), bodyMat, [0, 0.040, 0]);
  (function buildSmoothHead() {
    var geo = new THREE.SphereGeometry(0.10, 28, 22);
    var pos = geo.attributes.position;
    for (var i = 0; i < pos.count; i++) {
      var x = pos.getX(i);
      var y = pos.getY(i);
      var z = pos.getZ(i);
      // Normalize coordinates in [-1, 1]
      var nx = x / 0.10, ny = y / 0.10, nz = z / 0.10;
      // Elongate head vertically and narrow temples slightly
      x *= 0.86;
      y *= 1.15;
      z *= 0.98;
      // Taper lower half smoothly into a clean jawline & chin (no seams)
      if (ny < 0) {
        var jawT = Math.min(1, -ny);
        x *= (1.0 - 0.34 * jawT * jawT);
        if (nz > 0) {
          z += 0.014 * Math.sin(jawT * Math.PI) * nz; // gentle chin projection
        } else {
          z *= (1.0 - 0.25 * jawT); // cleaner rear neck / occiput curve
        }
      } else {
        // Slightly fuller upper cranium toward the back
        if (nz < 0) z *= 1.05;
      }
      // Subtle smooth brow & cheekbone contour on the front face
      if (nz > 0.35) {
        var faceW = (nz - 0.35) / 0.65;
        var eyeHollow = Math.exp(-Math.pow((ny - 0.08) / 0.20, 2)) * Math.exp(-Math.pow((Math.abs(nx) - 0.32) / 0.26, 2));
        z -= 0.006 * faceW * eyeHollow;
      }
      pos.setXYZ(i, x, y, z);
    }
    geo.computeVertexNormals();
    addScaledPart(rig.headGroup, geo, headMat, [0, 0.185, 0.004]);
    // Subtle smooth ears on sides so orientation reads cleanly from any angle
    [-1, 1].forEach(function (side) {
      addScaledPart(rig.headGroup, new THREE.SphereGeometry(0.024, 12, 10), headMat,
        [side * 0.082, 0.175, -0.010], [0.42, 1.15, 0.72]);
    });
  })();

  // Hip anchor markers
  rig.hipAnchorL = new THREE.Object3D();
  rig.hipAnchorL.position.set(PROPS.hipHalfW, -0.035, 0);
  rig.pelvis.add(rig.hipAnchorL);
  rig.hipAnchorR = new THREE.Object3D();
  rig.hipAnchorR.position.set(-PROPS.hipHalfW, -0.035, 0);
  rig.pelvis.add(rig.hipAnchorR);

  // --- Sculpted Limbs (closed rounded LatheGeometry caps overlapping every joint — zero gaps!) ---
  function buildUpperArm() {
    var g = new THREE.Group();
    var L = PROPS.upperArmLen;
    var core = latheProfile([
      [0.001, -0.038], [0.040, -0.022], [0.048, 0.01], [0.050, L * 0.45],
      [0.042, L * 0.86], [0.038, L], [0.026, L + 0.022], [0.001, L + 0.030]
    ], 16);
    addScaledPart(g, core, bodyMat, [0, 0, 0]);
    // Defined biceps & triceps proud of arm core
    addScaledPart(g, new THREE.SphereGeometry(0.048, 16, 12), muscleMats.biceps, [0, L * 0.50, 0.026], [0.88, 1.82, 0.76]);
    addScaledPart(g, new THREE.SphereGeometry(0.048, 16, 12), muscleMats.triceps, [0, L * 0.44, -0.026], [0.96, 1.90, 0.80]);
    addScaledPart(g, new THREE.SphereGeometry(0.042, 12, 10), jointMat, [0, L, 0]);
    athleteRoot.add(g);
    return g;
  }

  function buildForearm(side) {
    var g = new THREE.Group();
    var L = PROPS.forearmLen;
    // Forearm tapers into wrist at L - 0.042 so the palm & curled fingers center EXACTLY at y = L (grip center!)
    var wristY = L - 0.040;
    var prof = latheProfile([
      [0.001, -0.028], [0.032, -0.016], [0.042, 0.01], [0.046, wristY * 0.28],
      [0.038, wristY * 0.65], [0.026, wristY], [0.020, wristY + 0.014], [0.001, wristY + 0.022]
    ], 16);
    addScaledPart(g, prof, muscleMats.forearms, [0, 0, 0]);

    // Anatomical gripping hand centered at y = L (fist for bars/dumbbells + flat open palm for floor/bench)
    var hand = new THREE.Group();
    hand.position.set(0, L, 0);
    var fistGroup = new THREE.Group();
    // Palm (metacarpals behind grip center, connecting seamlessly to wrist at y = -0.040)
    addScaledPart(fistGroup, new THREE.SphereGeometry(0.037, 14, 12), jointMat, [0, -0.014, -0.016], [1.02, 1.05, 0.48]);
    // 4 curled fingers wrapping snugly around grip center (0, 0, 0)
    var fingerXs = [-0.026, -0.009, 0.009, 0.025];
    var fingerLens = [0.022, 0.026, 0.024, 0.019];
    for (var fi = 0; fi < 4; fi++) {
      var fx = fingerXs[fi];
      var fl = fingerLens[fi];
      // Proximal phalanx curving over top of bar (+Y -> +Z)
      addScaledPart(fistGroup, new THREE.CapsuleGeometry(0.0080, fl, 4, 8), jointMat,
        [fx, 0.016, -0.002], [1, 1, 1], [deg(66), 0, 0]);
      // Distal phalanx wrapping around front of bar (+Z -> -Y)
      addScaledPart(fistGroup, new THREE.CapsuleGeometry(0.0072, fl * 0.78, 4, 8), jointMat,
        [fx, 0.004, 0.016], [1, 1, 1], [deg(150), 0, 0]);
    }
    // Opposable thumb locking over fingers around bar
    var thumbDir = side || 1;
    addScaledPart(fistGroup, new THREE.CapsuleGeometry(0.0092, 0.022, 4, 8), jointMat,
      [-thumbDir * 0.032, -0.014, 0.002], [1, 1, 1], [deg(45), 0, thumbDir * deg(28)]);
    addScaledPart(fistGroup, new THREE.CapsuleGeometry(0.0082, 0.018, 4, 8), jointMat,
      [-thumbDir * 0.018, -0.002, 0.017], [1, 1, 1], [deg(90), 0, thumbDir * deg(64)]);
    hand.add(fistGroup);

    // Open flat palm lying horizontally in world XZ (for pushups & bench support), anchored right at wrist (0,0,0)
    var flatGroup = new THREE.Group();
    flatGroup.visible = false;
    // Rounded carpal / wrist joint cap bridging forearm directly into flat palm (zero detachment!)
    addScaledPart(flatGroup, new THREE.SphereGeometry(0.026, 12, 10), jointMat, [0, 0.0, 0.0], [1.05, 0.85, 1.05]);
    addScaledPart(flatGroup, new THREE.SphereGeometry(0.041, 14, 10), jointMat, [0, -0.014, 0.032], [1.04, 0.34, 1.16]);
    var flatFingers = [-0.028, -0.009, 0.010, 0.027];
    var flatLens = [0.050, 0.058, 0.054, 0.042];
    for (var ffi = 0; ffi < 4; ffi++) {
      addScaledPart(flatGroup, new THREE.CapsuleGeometry(0.0074, flatLens[ffi], 4, 8), jointMat,
        [flatFingers[ffi], -0.019, 0.080 + flatLens[ffi] * 0.25], [1, 0.85, 1], [Math.PI / 2, 0, 0]);
    }
    addScaledPart(flatGroup, new THREE.CapsuleGeometry(0.0086, 0.038, 4, 8), jointMat,
      [-thumbDir * 0.043, -0.019, 0.038], [1, 0.85, 1], [Math.PI / 2, 0, thumbDir * deg(42)]);
    hand.add(flatGroup);

    hand.userData.fistGroup = fistGroup;
    hand.userData.flatGroup = flatGroup;
    g.add(hand);
    g.userData.hand = hand;
    athleteRoot.add(g);
    return g;
  }

  function buildThigh() {
    var g = new THREE.Group();
    var L = PROPS.thighLen;
    var prof = latheProfile([
      [0.001, -0.055], [0.066, -0.032], [0.080, 0.01], [0.082, L * 0.30],
      [0.072, L * 0.66], [0.056, L * 0.94], [0.044, L + 0.024], [0.001, L + 0.038]
    ], 18);
    addScaledPart(g, prof, bodyMat, [0, 0, 0]);
    // Defined sculpted quadriceps (rectus femoris + teardrop) & hamstrings proud of thigh core
    addScaledPart(g, new THREE.SphereGeometry(0.062, 16, 12), muscleMats.quads, [0, L * 0.46, 0.036], [1.06, 2.38, 0.76]);
    addScaledPart(g, new THREE.SphereGeometry(0.048, 14, 10), muscleMats.quads, [0.026, L * 0.68, 0.026], [0.88, 1.38, 0.74]);
    addScaledPart(g, new THREE.SphereGeometry(0.058, 16, 12), muscleMats.hamstrings, [0, L * 0.46, -0.034], [1.00, 2.28, 0.76]);
    addScaledPart(g, new THREE.SphereGeometry(0.056, 14, 10), jointMat, [0, L, 0.004], [0.96, 0.96, 1.0]);
    athleteRoot.add(g);
    return g;
  }

  function buildShin() {
    var g = new THREE.Group();
    var L = PROPS.shinLen;
    var prof = latheProfile([
      [0.001, -0.036], [0.044, -0.018], [0.050, 0.01], [0.053, L * 0.28],
      [0.042, L * 0.62], [0.034, L * 0.92], [0.030, L + 0.020], [0.001, L + 0.032]
    ], 16);
    addScaledPart(g, prof, bodyMat, [0, 0, 0]);
    addScaledPart(g, new THREE.SphereGeometry(0.045, 14, 12), muscleMats.calves, [0.017, L * 0.30, -0.028], [0.82, 1.90, 0.84]);
    addScaledPart(g, new THREE.SphereGeometry(0.045, 14, 12), muscleMats.calves, [-0.017, L * 0.32, -0.028], [0.82, 1.85, 0.84]);
    addScaledPart(g, new THREE.SphereGeometry(0.039, 12, 10), jointMat, [0, L, 0]);
    athleteRoot.add(g);
    return g;
  }

  function buildFoot(side) {
    var g = new THREE.Group();
    var s = side || 1;
    // Anatomical sculpted foot: heel + arch + forefoot + 5 distinct toes, flat sole at y = -0.075
    // Heel & calcaneus
    addScaledPart(g, new THREE.SphereGeometry(0.040, 14, 10), shoeMat, [0, -0.044, -0.022], [0.90, 0.78, 1.05]);
    // Midfoot / instep sloping gently from ankle (0,0,0) down toward toes
    addScaledPart(g, new THREE.CapsuleGeometry(0.036, 0.105, 8, 14), shoeMat,
      [0, -0.046, 0.046], [1.06, 0.92, 0.68], [deg(82), 0, 0]);
    // Forefoot / ball of foot (wider pad)
    addScaledPart(g, new THREE.SphereGeometry(0.044, 14, 10), shoeMat, [0, -0.055, 0.112], [1.08, 0.48, 0.92]);
    // 5 anatomical toes (big toe medial -> pinky toe lateral)
    var toeSpec = [
      { x: -s * 0.030, z: 0.156, r: 0.0125, len: 0.022 }, // big toe
      { x: -s * 0.011, z: 0.160, r: 0.0092, len: 0.021 },
      { x:  s * 0.006, z: 0.156, r: 0.0085, len: 0.018 },
      { x:  s * 0.021, z: 0.149, r: 0.0078, len: 0.015 },
      { x:  s * 0.034, z: 0.140, r: 0.0070, len: 0.012 }  // pinky toe
    ];
    for (var ti = 0; ti < toeSpec.length; ti++) {
      var td = toeSpec[ti];
      addScaledPart(g, new THREE.CapsuleGeometry(td.r, td.len, 5, 8), shoeMat,
        [td.x, -0.060, td.z], [1, 1, 0.85], [Math.PI / 2, 0, 0]);
    }
    athleteRoot.add(g);
    return g;
  }

  rig.upperArmL = buildUpperArm();
  rig.upperArmR = buildUpperArm();
  rig.forearmL = buildForearm(1);
  rig.forearmR = buildForearm(-1);
  rig.thighL = buildThigh();
  rig.thighR = buildThigh();
  rig.shinL = buildShin();
  rig.shinR = buildShin();
  rig.footL = buildFoot(1);
  rig.footR = buildFoot(-1);

  // ------------------------------------------------------------------ 3D Equipment & Racks
  var equipGroup = new THREE.Group();
  scene.add(equipGroup);

  var activeEquipment = null;
  var dynamicProps = {};

  function clearEquipment() {
    while (equipGroup.children.length > 0) equipGroup.remove(equipGroup.children[0]);
    dynamicProps = {};
    activeEquipment = null;
  }

  function addBox(parent, w, h, d, mat, pos, rot) {
    var m = makeShadowMesh(new THREE.BoxGeometry(w, h, d), mat);
    if (pos) m.position.set(pos[0], pos[1], pos[2]);
    if (rot) m.rotation.set(rot[0], rot[1], rot[2]);
    parent.add(m);
    return m;
  }

  function addCyl(parent, rt, rb, h, mat, pos, rot) {
    var m = makeShadowMesh(new THREE.CylinderGeometry(rt, rb, h, 20), mat);
    if (pos) m.position.set(pos[0], pos[1], pos[2]);
    if (rot) m.rotation.set(rot[0], rot[1], rot[2]);
    parent.add(m);
    return m;
  }

  function createBarbellMesh(bigPlates) {
    var g = new THREE.Group();
    addCyl(g, 0.015, 0.015, 2.04, metalMat, [0, 0, 0], [0, 0, Math.PI / 2]);
    var rOuter = bigPlates ? 0.225 : 0.15;
    [-1, 1].forEach(function (side) {
      // Sleeve + collar
      addCyl(g, 0.026, 0.026, 0.30, metalMat, [side * 0.80, 0, 0], [0, 0, Math.PI / 2]);
      addCyl(g, 0.032, 0.032, 0.035, metalDarkMat, [side * 0.65, 0, 0], [0, 0, Math.PI / 2]);
      // Inner big plate
      addCyl(g, rOuter, rOuter, 0.044, plateMat, [side * 0.72, 0, 0], [0, 0, Math.PI / 2]);
      addCyl(g, rOuter * 0.88, rOuter * 0.88, 0.048, plateRimMat, [side * 0.72, 0, 0], [0, 0, Math.PI / 2]);
      // Second plate
      addCyl(g, rOuter * 0.84, rOuter * 0.84, 0.038, plateMat, [side * 0.775, 0, 0], [0, 0, Math.PI / 2]);
      addCyl(g, 0.040, 0.040, 0.056, metalDarkMat, [side * 0.72, 0, 0], [0, 0, Math.PI / 2]);
    });
    equipGroup.add(g);
    return g;
  }

  function createDumbbellMesh() {
    var g = new THREE.Group();
    addCyl(g, 0.015, 0.015, 0.14, metalMat, [0, 0, 0], [0, 0, Math.PI / 2]);
    [-0.086, 0.086].forEach(function (x) {
      addCyl(g, 0.075, 0.075, 0.048, plateMat, [x, 0, 0], [0, 0, Math.PI / 2]);
      addCyl(g, 0.056, 0.056, 0.052, plateRimMat, [x, 0, 0], [0, 0, Math.PI / 2]);
    });
    equipGroup.add(g);
    return g;
  }

  function createCableLine() {
    var m = makeShadowMesh(new THREE.CylinderGeometry(0.006, 0.006, 1.0, 8), cableMat);
    m.castShadow = false;
    equipGroup.add(m);
    return m;
  }

  function updateCableLine(lineMesh, pA, pB) {
    var diff = new V3().subVectors(pB, pA);
    var len = Math.max(0.01, diff.length());
    lineMesh.scale.set(1, len, 1);
    lineMesh.position.copy(pA).addScaledVector(diff, 0.5);
    lineMesh.quaternion.setFromUnitVectors(UP, diff.clone().divideScalar(len));
  }

  function buildBenchFlat(zOffset) {
    var g = new THREE.Group();
    g.position.set(0, 0, zOffset || 0);
    // Pad spans z = -0.80 .. +0.58 so athlete's head and upper back rest fully on the bench
    addBox(g, 0.30, 0.07, 1.38, padMat, [0, 0.42, -0.11]);
    addBox(g, 0.06, 0.38, 0.06, frameMat, [0, 0.19, 0.40]);
    addBox(g, 0.06, 0.38, 0.06, frameMat, [0, 0.19, -0.56]);
    addBox(g, 0.46, 0.045, 0.06, frameMat, [0, 0.022, 0.40]);
    addBox(g, 0.46, 0.045, 0.06, frameMat, [0, 0.022, -0.56]);
    addBox(g, 0.06, 0.06, 0.98, frameMat, [0, 0.34, -0.08]);
    equipGroup.add(g);
    return g;
  }

  function buildBenchIncline(angleDeg) {
    var g = new THREE.Group();
    var rad = deg(angleDeg || 32);
    addBox(g, 0.46, 0.045, 0.06, frameMat, [0, 0.022, 0.40]);
    addBox(g, 0.46, 0.045, 0.06, frameMat, [0, 0.022, -0.45]);
    addBox(g, 0.06, 0.06, 0.90, frameMat, [0, 0.12, -0.02]);
    addBox(g, 0.06, 0.34, 0.06, frameMat, [0, 0.25, 0.22]);
    addBox(g, 0.30, 0.07, 0.36, padMat, [0, 0.42, 0.14], [deg(-10), 0, 0]);
    var backPivot = new THREE.Group();
    backPivot.position.set(0, 0.42, -0.05);
    backPivot.rotation.x = -(Math.PI / 2 - rad);
    addBox(backPivot, 0.30, 0.84, 0.07, padMat, [0, 0.42, -0.035]);
    g.add(backPivot);
    addBox(g, 0.05, 0.46, 0.05, frameMat, [0, 0.30, -0.34], [deg(-24), 0, 0]);
    equipGroup.add(g);
    return g;
  }

  function buildWeightStackTower(x, z, height) {
    var h = height || 1.76;
    var g = new THREE.Group();
    // Heavy steel outer frame & floor stabilizer feet
    addBox(g, 0.44, 0.05, 0.42, frameMat, [x, 0.025, z]);
    [-0.19, 0.19].forEach(function (dx) {
      addBox(g, 0.055, h, 0.06, frameMat, [x + dx, h * 0.5, z]);
    });
    addBox(g, 0.44, 0.06, 0.07, frameMat, [x, h, z]);
    // Twin chrome guide rods
    [-0.10, 0.10].forEach(function (dx) {
      addCyl(g, 0.011, 0.011, h - 0.10, metalMat, [x + dx, h * 0.5, z]);
    });
    // Stacked weight plates (9 crisp plates)
    for (var i = 0; i < 9; i++) {
      addBox(g, 0.28, 0.052, 0.12, plateMat, [x, 0.14 + i * 0.064, z]);
    }
    // Top pulley wheel housing
    addCyl(g, 0.065, 0.065, 0.036, metalDarkMat, [x, h - 0.08, z + 0.06], [0, 0, Math.PI / 2]);
    equipGroup.add(g);
    return g;
  }

  function buildEquipment(type) {
    clearEquipment();
    activeEquipment = type;
    if (!type || type === "none") return;

    if (type === "barbell" || type === "barbell_small") {
      dynamicProps.barbell = createBarbellMesh(type === "barbell");
    } else if (type === "barbell_bench") {
      buildBenchFlat(0);
      // Realistic Olympic bench press rack positioned behind athlete's head
      [-0.56, 0.56].forEach(function (x) {
        addBox(equipGroup, 0.06, 1.24, 0.06, frameMat, [x, 0.62, -0.64]);
        addBox(equipGroup, 0.06, 0.05, 0.58, frameMat, [x, 0.025, -0.44]);
        addBox(equipGroup, 0.045, 0.58, 0.045, frameMat, [x, 0.26, -0.38], [deg(-42), 0, 0]);
        addBox(equipGroup, 0.07, 0.04, 0.10, metalDarkMat, [x, 1.06, -0.58]);
        addBox(equipGroup, 0.07, 0.04, 0.10, metalDarkMat, [x, 0.90, -0.58]);
      });
      addBox(equipGroup, 1.18, 0.06, 0.06, frameMat, [0, 0.22, -0.64]);
      dynamicProps.barbell = createBarbellMesh(true);
    } else if (type === "dumbbells") {
      dynamicProps.dbL = createDumbbellMesh();
      dynamicProps.dbR = createDumbbellMesh();
    } else if (type === "dumbbell_single") {
      dynamicProps.dbSingle = createDumbbellMesh();
    } else if (type === "dumbbells_bench_flat") {
      buildBenchFlat(0);
      dynamicProps.dbL = createDumbbellMesh();
      dynamicProps.dbR = createDumbbellMesh();
    } else if (type === "barbell_bench_flat") {
      buildBenchFlat(0);
      dynamicProps.barbell = createBarbellMesh(false);
    } else if (type === "dumbbells_bench_incline") {
      buildBenchIncline(32);
      dynamicProps.dbL = createDumbbellMesh();
      dynamicProps.dbR = createDumbbellMesh();
    } else if (type === "dumbbells_bench_seated") {
      buildBenchIncline(78);
      dynamicProps.dbL = createDumbbellMesh();
      dynamicProps.dbR = createDumbbellMesh();
    } else if (type === "dumbbells_rear_bench") {
      buildBenchFlat(-1.14);
      dynamicProps.dbL = createDumbbellMesh();
      dynamicProps.dbR = createDumbbellMesh();
    } else if (type === "dumbbell_row_bench") {
      buildBenchFlat(0);
      dynamicProps.dbR = createDumbbellMesh();
    } else if (type === "pullup_bar") {
      [-0.68, 0.68].forEach(function (x) {
        addBox(equipGroup, 0.06, 2.34, 0.06, frameMat, [x, 1.17, 0]);
        addBox(equipGroup, 0.10, 0.04, 0.72, frameMat, [x, 0.02, 0]);
        addBox(equipGroup, 0.04, 0.45, 0.04, frameMat, [x, 0.20, 0.18], [deg(-42), 0, 0]);
        addBox(equipGroup, 0.04, 0.45, 0.04, frameMat, [x, 0.20, -0.18], [deg(42), 0, 0]);
      });
      addCyl(equipGroup, 0.018, 0.018, 1.42, metalMat, [0, 2.28, 0], [0, 0, Math.PI / 2]);
    } else if (type === "dip_bars") {
      [-0.29, 0.29].forEach(function (x) {
        addBox(equipGroup, 0.05, 1.24, 0.05, frameMat, [x, 0.62, -0.32]);
        addBox(equipGroup, 0.05, 0.04, 0.76, frameMat, [x, 0.02, 0]);
        addCyl(equipGroup, 0.020, 0.020, 0.66, metalMat, [x, 1.24, 0.0], [Math.PI / 2, 0, 0]);
      });
      addBox(equipGroup, 0.62, 0.05, 0.05, frameMat, [0, 0.14, -0.32]);
    } else if (type === "leg_press") {
      // Heavy-duty 45-degree gym leg press machine
      // Floor H-frame (two longitudinal beams + crossbars + rubber feet)
      [-0.36, 0.36].forEach(function (x) {
        addBox(equipGroup, 0.07, 0.06, 1.92, frameMat, [x, 0.03, 0.06]);
      });
      [-0.86, -0.22, 0.96].forEach(function (z) {
        addBox(equipGroup, 0.78, 0.06, 0.07, frameMat, [0, 0.03, z]);
      });

      // Seat support chassis & backrest struts (solid steel, nothing floating)
      [-0.22, 0.22].forEach(function (x) {
        addBox(equipGroup, 0.055, 0.42, 0.055, frameMat, [x, 0.21, -0.24]);
        addBox(equipGroup, 0.055, 0.74, 0.055, frameMat, [x, 0.37, -0.82]);
        // Diagonal brace under backrest
        addBox(equipGroup, 0.05, 0.72, 0.05, frameMat, [x, 0.48, -0.56], [deg(-42), 0, 0]);
      });
      // Seat cushion + steel backing plate (top surface y = 0.445, athlete glutes sit cleanly on top!)
      addBox(equipGroup, 0.46, 0.04, 0.44, metalDarkMat, [0, 0.39, -0.24], [deg(10), 0, 0]);
      addBox(equipGroup, 0.44, 0.075, 0.42, padMat, [0, 0.44, -0.24], [deg(10), 0, 0]);
      // Angled backrest + headrest + steel backing plate
      addBox(equipGroup, 0.46, 0.84, 0.04, metalDarkMat, [0, 0.77, -0.66], [deg(-42), 0, 0]);
      addBox(equipGroup, 0.44, 0.82, 0.075, padMat, [0, 0.80, -0.63], [deg(-42), 0, 0]);
      addBox(equipGroup, 0.28, 0.16, 0.08, padMat, [0, 1.15, -0.92], [deg(-42), 0, 0]);
      // Side grip handles & safety lock levers next to hips
      [-0.27, 0.27].forEach(function (x) {
        addCyl(equipGroup, 0.017, 0.017, 0.32, metalDarkMat, [x, 0.56, -0.22], [deg(80), 0, 0]);
        addBox(equipGroup, 0.04, 0.18, 0.04, frameMat, [x, 0.47, -0.30]);
      });

      // Front upright towers supporting the 45° guide rails (aligned exactly to sled bearing path y - z = 0.64)
      [-0.36, 0.36].forEach(function (x) {
        addBox(equipGroup, 0.07, 1.54, 0.07, frameMat, [x, 0.77, 0.86]);
        // Lower angled frame beams beneath guide rails
        addBox(equipGroup, 0.06, 1.48, 0.06, frameMat, [x, 0.82, 0.35], [deg(45), 0, 0]);
        // Chrome linear guide rails at 45° passing right through sled linear bearings
        addCyl(equipGroup, 0.020, 0.020, 1.46, metalMat, [x * 0.86, 0.99, 0.35], [deg(45), 0, 0]);
        // Top bumper caps
        addBox(equipGroup, 0.08, 0.08, 0.10, metalDarkMat, [x, 1.52, 0.86]);
      });
      addBox(equipGroup, 0.78, 0.07, 0.07, frameMat, [0, 1.52, 0.86]);
      addBox(equipGroup, 0.78, 0.06, 0.06, frameMat, [0, 0.48, 0.86]);

      // Sliding 45° carriage sled with diamond footplate, linear bearings & loaded Olympic plates
      var sled = new THREE.Group();
      // Main diamond footplate (tilted -45° so front face normal points down-back toward athlete's feet)
      addBox(sled, 0.62, 0.50, 0.045, frameMat, [0, 0, 0], [deg(-45), 0, 0]);
      addBox(sled, 0.56, 0.44, 0.020, plateMat, [0, -0.022, -0.022], [deg(-45), 0, 0]);
      // Sled rear carriage frame & linear bearing sleeves hugging the chrome rails
      [-0.31, 0.31].forEach(function (x) {
        addCyl(sled, 0.036, 0.036, 0.24, metalDarkMat, [x, -0.06, 0.06], [deg(45), 0, 0]);
        // Plate loading horns + twin Olympic plates on each side
        addCyl(sled, 0.024, 0.024, 0.30, metalMat, [x + (x > 0 ? 0.14 : -0.14), 0.04, 0.12], [0, 0, Math.PI / 2]);
        var px = x > 0 ? 0.38 : -0.38;
        addCyl(sled, 0.21, 0.21, 0.044, plateMat, [px, 0.04, 0.12], [0, 0, Math.PI / 2]);
        addCyl(sled, 0.185, 0.185, 0.048, plateRimMat, [px, 0.04, 0.12], [0, 0, Math.PI / 2]);
        addCyl(sled, 0.19, 0.19, 0.038, plateMat, [px + (x > 0 ? 0.052 : -0.052), 0.04, 0.12], [0, 0, Math.PI / 2]);
      });
      equipGroup.add(sled);
      dynamicProps.sled = sled;
    } else if (type === "leg_curl_machine") {
      // Dedicated prone leg curl machine: two-part angled bench + side grips + pivoting lever arm with roller
      addBox(equipGroup, 0.56, 0.05, 1.38, frameMat, [0, 0.025, 0.06]);
      [-0.22, 0.22].forEach(function (x) {
        addBox(equipGroup, 0.055, 0.52, 0.055, frameMat, [x, 0.26, 0.52]);
        addBox(equipGroup, 0.055, 0.52, 0.055, frameMat, [x, 0.26, -0.32]);
      });
      // Main torso & thigh pad ends at z = -0.34 so shins hang cleanly off the back edge
      addBox(equipGroup, 0.44, 0.075, 0.98, padMat, [0, 0.56, 0.15]);
      // Front grip handles
      [-0.26, 0.26].forEach(function (x) {
        addCyl(equipGroup, 0.016, 0.016, 0.26, metalDarkMat, [x, 0.46, 0.64], [0, 0, 0]);
        addBox(equipGroup, 0.04, 0.04, 0.14, frameMat, [x, 0.54, 0.58]);
      });
      // Pivot hub below knee axis (0, 0.50, -0.36) so thighs & knees clear it completely
      addCyl(equipGroup, 0.042, 0.042, 0.50, metalDarkMat, [0, 0.50, -0.36], [0, 0, Math.PI / 2]);
      var roller = new THREE.Group();
      addCyl(roller, 0.052, 0.052, 0.46, padMat, [0, 0, 0], [0, 0, Math.PI / 2]);
      equipGroup.add(roller);
      dynamicProps.roller = roller;
      dynamicProps.rollerPivot = new V3(0, 0.50, -0.36);
      dynamicProps.rollerArmL = makeShadowMesh(new THREE.BoxGeometry(0.04, 1.0, 0.04), frameMat);
      dynamicProps.rollerArmR = makeShadowMesh(new THREE.BoxGeometry(0.04, 1.0, 0.04), frameMat);
      equipGroup.add(dynamicProps.rollerArmL);
      equipGroup.add(dynamicProps.rollerArmR);
    } else if (type === "leg_ext_machine") {
      // Dedicated seated leg extension machine: rigid frame, seat, connected backrest, side grips & knee-axis lever
      addBox(equipGroup, 0.56, 0.05, 1.08, frameMat, [0, 0.025, 0.02]);
      [-0.22, 0.22].forEach(function (x) {
        addBox(equipGroup, 0.055, 0.46, 0.055, frameMat, [x, 0.23, 0.26]);
        addBox(equipGroup, 0.055, 0.46, 0.055, frameMat, [x, 0.23, -0.26]);
        // Backrest steel upright seamlessly connecting seat to backrest
        addBox(equipGroup, 0.05, 0.78, 0.05, frameMat, [x, 0.78, -0.34], [deg(-12), 0, 0]);
        // Side grip handles
        addCyl(equipGroup, 0.016, 0.016, 0.28, metalDarkMat, [x * 1.18, 0.58, 0.04], [Math.PI / 2, 0, 0]);
      });
      // Seat & backrest pads
      addBox(equipGroup, 0.44, 0.075, 0.54, padMat, [0, 0.46, 0.02]);
      addBox(equipGroup, 0.42, 0.68, 0.075, padMat, [0, 0.80, -0.28], [deg(-12), 0, 0]);
      // Pivot hub at knee axis (0, 0.48, 0.32)
      addCyl(equipGroup, 0.055, 0.055, 0.50, metalDarkMat, [0, 0.48, 0.32], [0, 0, Math.PI / 2]);
      var extRoller = new THREE.Group();
      addCyl(extRoller, 0.052, 0.052, 0.46, padMat, [0, 0, 0], [0, 0, Math.PI / 2]);
      equipGroup.add(extRoller);
      dynamicProps.roller = extRoller;
      dynamicProps.rollerPivot = new V3(0, 0.48, 0.32);
      dynamicProps.rollerArmL = makeShadowMesh(new THREE.BoxGeometry(0.04, 1.0, 0.04), frameMat);
      dynamicProps.rollerArmR = makeShadowMesh(new THREE.BoxGeometry(0.04, 1.0, 0.04), frameMat);
      equipGroup.add(dynamicProps.rollerArmL);
      equipGroup.add(dynamicProps.rollerArmR);
    } else if (type === "calf_seated_machine") {
      addBox(equipGroup, 0.34, 0.07, 0.38, padMat, [0, 0.46, -0.18]);
      addBox(equipGroup, 0.06, 0.44, 0.06, frameMat, [0, 0.22, -0.18]);
      // Low narrow toe block (top y = 0.10, rear edge z = 0.34) so balls of feet sit ON top & heels drop cleanly behind
      addBox(equipGroup, 0.44, 0.08, 0.10, frameMat, [0, 0.06, 0.39]);
      addBox(equipGroup, 0.44, 0.04, 0.88, frameMat, [0, 0.02, 0.16]);
      // Front pivot post & hub supporting the hinged calf lever arm
      addBox(equipGroup, 0.06, 0.66, 0.06, frameMat, [0, 0.33, 0.54]);
      addCyl(equipGroup, 0.04, 0.04, 0.14, metalDarkMat, [0, 0.64, 0.54], [0, 0, Math.PI / 2]);
      var kneePad = new THREE.Group();
      addCyl(kneePad, 0.055, 0.055, 0.44, padMat, [0, 0, 0], [0, 0, Math.PI / 2]);
      equipGroup.add(kneePad);
      dynamicProps.calfPad = kneePad;
      dynamicProps.calfPivot = new V3(0, 0.64, 0.54);
      dynamicProps.calfLever = makeShadowMesh(new THREE.BoxGeometry(0.055, 1.0, 0.055), frameMat);
      equipGroup.add(dynamicProps.calfLever);
      var calfPlate = new THREE.Group();
      addCyl(calfPlate, 0.16, 0.16, 0.05, plateMat, [0, 0, 0], [0, 0, Math.PI / 2]);
      addCyl(calfPlate, 0.14, 0.14, 0.054, plateRimMat, [0, 0, 0], [0, 0, Math.PI / 2]);
      equipGroup.add(calfPlate);
      dynamicProps.calfPlate = calfPlate;
    } else if (type === "calf_standing_machine") {
      // Narrow front toe block (top y = 0.12, rear edge z = 0.08) so forefoot rests cleanly ON top
      addBox(equipGroup, 0.48, 0.10, 0.11, frameMat, [0, 0.07, 0.135]);
      addBox(equipGroup, 0.08, 1.85, 0.08, frameMat, [0, 0.925, -0.44]);
      addBox(equipGroup, 0.56, 0.04, 0.74, frameMat, [0, 0.02, -0.14]);
      var shPads = new THREE.Group();
      [-0.19, 0.19].forEach(function (x) {
        addBox(shPads, 0.12, 0.07, 0.24, padMat, [x, 0, 0]);
      });
      // Front vertical grip handles mounted to shoulder carriage
      [-0.27, 0.27].forEach(function (x) {
        addBox(shPads, 0.04, 0.04, 0.24, frameMat, [x, -0.02, 0.12]);
        addCyl(shPads, 0.017, 0.017, 0.20, metalDarkMat, [x, -0.12, 0.24], [0, 0, 0]);
      });
      addBox(shPads, 0.42, 0.05, 0.44, frameMat, [0, 0.05, -0.22]);
      equipGroup.add(shPads);
      dynamicProps.calfPad = shPads;
    } else if (type === "chest_press_machine") {
      // Modern commercial seated chest press with weight stack tower, overhead pivot & L-arms
      buildBenchIncline(82);
      buildWeightStackTower(0, -0.78, 1.72);
      // Floor H-frame tying bench to weight stack and side uprights
      addBox(equipGroup, 0.96, 0.05, 0.06, frameMat, [0, 0.025, -0.34]);
      addBox(equipGroup, 0.06, 0.05, 0.56, frameMat, [0, 0.025, -0.58]);
      // Side uprights & overhead pivot bar
      [-0.46, 0.46].forEach(function (x) {
        addBox(equipGroup, 0.06, 1.62, 0.06, frameMat, [x, 0.81, -0.34]);
        addBox(equipGroup, 0.055, 0.055, 0.46, frameMat, [x, 1.60, -0.56]);
        addCyl(equipGroup, 0.045, 0.045, 0.09, metalDarkMat, [x, 1.56, -0.26], [0, 0, Math.PI / 2]);
      });
      addBox(equipGroup, 0.98, 0.06, 0.06, frameMat, [0, 1.60, -0.34]);
      // Ergonomic grip handles (vertical neutral-press grips) + articulated L-lever arms
      var hL = makeShadowMesh(new THREE.CylinderGeometry(0.017, 0.017, 0.22, 12), metalDarkMat);
      var hR = makeShadowMesh(new THREE.CylinderGeometry(0.017, 0.017, 0.22, 12), metalDarkMat);
      equipGroup.add(hL); equipGroup.add(hR);
      dynamicProps.handleL = hL;
      dynamicProps.handleR = hR;
      dynamicProps.cpArmTopL = makeShadowMesh(new THREE.BoxGeometry(0.045, 1.0, 0.045), frameMat);
      dynamicProps.cpArmTopR = makeShadowMesh(new THREE.BoxGeometry(0.045, 1.0, 0.045), frameMat);
      dynamicProps.cpArmInL = makeShadowMesh(new THREE.BoxGeometry(0.040, 1.0, 0.040), metalDarkMat);
      dynamicProps.cpArmInR = makeShadowMesh(new THREE.BoxGeometry(0.040, 1.0, 0.040), metalDarkMat);
      equipGroup.add(dynamicProps.cpArmTopL); equipGroup.add(dynamicProps.cpArmTopR);
      equipGroup.add(dynamicProps.cpArmInL); equipGroup.add(dynamicProps.cpArmInR);
    } else if (type === "pec_deck_machine") {
      // Modern commercial Pec Deck / Butterfly fly machine with weight stack, overhead cams & vertical fly arms
      buildBenchIncline(84);
      buildWeightStackTower(0, -0.76, 1.78);
      addBox(equipGroup, 0.06, 0.05, 0.56, frameMat, [0, 0.025, -0.56]);
      // Overhead cantilever beam + twin circular cam hubs directly above shoulder line
      addBox(equipGroup, 0.08, 0.07, 0.68, frameMat, [0, 1.72, -0.44]);
      addBox(equipGroup, 0.86, 0.065, 0.07, frameMat, [0, 1.72, -0.14]);
      [-0.38, 0.38].forEach(function (x) {
        addCyl(equipGroup, 0.075, 0.075, 0.05, metalDarkMat, [x, 1.66, -0.14]);
      });
      var pL = makeShadowMesh(new THREE.CylinderGeometry(0.017, 0.017, 0.28, 12), metalDarkMat);
      var pR = makeShadowMesh(new THREE.CylinderGeometry(0.017, 0.017, 0.28, 12), metalDarkMat);
      equipGroup.add(pL); equipGroup.add(pR);
      dynamicProps.handleL = pL;
      dynamicProps.handleR = pR;
      // Overhead horizontal swing arms + vertical drop tubes down to grips
      dynamicProps.pecTopL = makeShadowMesh(new THREE.BoxGeometry(0.040, 1.0, 0.040), frameMat);
      dynamicProps.pecTopR = makeShadowMesh(new THREE.BoxGeometry(0.040, 1.0, 0.040), frameMat);
      dynamicProps.pecDropL = makeShadowMesh(new THREE.CylinderGeometry(0.018, 0.018, 1.0, 12), metalMat);
      dynamicProps.pecDropR = makeShadowMesh(new THREE.CylinderGeometry(0.018, 0.018, 1.0, 12), metalMat);
      equipGroup.add(dynamicProps.pecTopL); equipGroup.add(dynamicProps.pecTopR);
      equipGroup.add(dynamicProps.pecDropL); equipGroup.add(dynamicProps.pecDropR);
    } else if (type === "lever_row_machine") {
      // Full commercial Hammer-Strength plate-loaded seated lever row machine
      // Heavy floor H-frame + twin side footplate rests
      addBox(equipGroup, 0.82, 0.045, 0.08, frameMat, [0, 0.022, 0.56]);
      addBox(equipGroup, 0.82, 0.045, 0.08, frameMat, [0, 0.022, -0.24]);
      addBox(equipGroup, 0.08, 0.045, 0.88, frameMat, [0, 0.022, 0.16]);
      [-0.36, 0.36].forEach(function (x) {
        addBox(equipGroup, 0.06, 0.045, 0.88, frameMat, [x, 0.022, 0.16]);
      });
      // Twin angled diamond footplates beside chest column
      [-0.24, 0.24].forEach(function (x) {
        addBox(equipGroup, 0.18, 0.04, 0.28, metalDarkMat, [x, 0.06, 0.36], [deg(-18), 0, 0]);
      });
      // Seat post, adjustment stem & seat pad
      addBox(equipGroup, 0.07, 0.42, 0.07, frameMat, [0, 0.21, -0.10]);
      addBox(equipGroup, 0.05, 0.12, 0.05, metalMat, [0, 0.40, -0.10]);
      addBox(equipGroup, 0.36, 0.075, 0.38, padMat, [0, 0.45, -0.08]);
      // Central chest-pad column & angled chest cushion
      addBox(equipGroup, 0.07, 0.88, 0.07, frameMat, [0, 0.46, 0.37], [deg(-8), 0, 0]);
      addBox(equipGroup, 0.06, 0.06, 0.18, frameMat, [0, 0.98, 0.31], [deg(-14), 0, 0]);
      addBox(equipGroup, 0.30, 0.36, 0.075, padMat, [0, 1.04, 0.25], [deg(-14), 0, 0]);
      // Front portal tower with overhead pivot hubs (at x = ±0.35, y = 1.38, z = 0.56)
      [-0.35, 0.35].forEach(function (x) {
        addBox(equipGroup, 0.065, 1.40, 0.065, frameMat, [x, 0.70, 0.56]);
        addBox(equipGroup, 0.055, 0.60, 0.055, frameMat, [x, 0.28, 0.38], [deg(36), 0, 0]);
        addCyl(equipGroup, 0.052, 0.052, 0.09, metalDarkMat, [x, 1.36, 0.56], [0, 0, Math.PI / 2]);
      });
      addBox(equipGroup, 0.78, 0.065, 0.065, frameMat, [0, 1.38, 0.56]);
      // Moving ergonomic neutral handles + twin articulated lever arms + plate-loaded weight horns
      var rL = makeShadowMesh(new THREE.CylinderGeometry(0.017, 0.017, 0.22, 12), metalDarkMat);
      var rR = makeShadowMesh(new THREE.CylinderGeometry(0.017, 0.017, 0.22, 12), metalDarkMat);
      equipGroup.add(rL); equipGroup.add(rR);
      dynamicProps.handleL = rL;
      dynamicProps.handleR = rR;
      dynamicProps.lrArmTopL = makeShadowMesh(new THREE.BoxGeometry(0.048, 1.0, 0.048), frameMat);
      dynamicProps.lrArmTopR = makeShadowMesh(new THREE.BoxGeometry(0.048, 1.0, 0.048), frameMat);
      dynamicProps.lrArmInL = makeShadowMesh(new THREE.BoxGeometry(0.040, 1.0, 0.040), metalDarkMat);
      dynamicProps.lrArmInR = makeShadowMesh(new THREE.BoxGeometry(0.040, 1.0, 0.040), metalDarkMat);
      equipGroup.add(dynamicProps.lrArmTopL); equipGroup.add(dynamicProps.lrArmTopR);
      equipGroup.add(dynamicProps.lrArmInL); equipGroup.add(dynamicProps.lrArmInR);
      function buildLeverPlate(side) {
        var pg = new THREE.Group();
        addCyl(pg, 0.022, 0.022, 0.24, metalMat, [side * 0.08, 0, 0], [0, 0, Math.PI / 2]);
        addCyl(pg, 0.19, 0.19, 0.040, plateMat, [side * 0.09, 0, 0], [0, 0, Math.PI / 2]);
        addCyl(pg, 0.165, 0.165, 0.044, plateRimMat, [side * 0.09, 0, 0], [0, 0, Math.PI / 2]);
        addCyl(pg, 0.17, 0.17, 0.036, plateMat, [side * 0.14, 0, 0], [0, 0, Math.PI / 2]);
        return pg;
      }
      dynamicProps.lrPlateL = buildLeverPlate(1);
      dynamicProps.lrPlateR = buildLeverPlate(-1);
      equipGroup.add(dynamicProps.lrPlateL); equipGroup.add(dynamicProps.lrPlateR);
    } else if (type === "hyperext_bench") {
      // Realistic 45-deg Roman chair: floor base, front support post under thigh pad (clear of legs),
      // rear footplate + Achilles roller cleanly behind ankles
      addBox(equipGroup, 0.54, 0.04, 1.18, frameMat, [0, 0.02, -0.12]);
      // Front diagonal column supporting thigh pad from the FRONT (+Z side, 100% clear of knees/shins!)
      addBox(equipGroup, 0.075, 0.65, 0.075, frameMat, [0, 0.30, 0.24], [deg(-24), 0, 0]);
      // Rear vertical-angled post STRICTLY BEHIND footplate (z = -0.60, 100% clear of ankles/shins!)
      addBox(equipGroup, 0.065, 0.36, 0.065, frameMat, [0, 0.18, -0.60], [deg(-16), 0, 0]);
      // Thigh support pad angled 46deg flush underneath upper thighs (exact 0mm contact — zero clipping, zero gap!)
      addBox(equipGroup, 0.44, 0.075, 0.24, padMat, [0, 0.596, 0.088], [deg(-46), 0, 0]);
      // Twin side support handles beside the thigh pad
      [-0.25, 0.25].forEach(function (x) {
        addBox(equipGroup, 0.035, 0.035, 0.14, frameMat, [x, 0.56, 0.14], [deg(-46), 0, 0]);
        addCyl(equipGroup, 0.016, 0.016, 0.16, metalDarkMat, [x, 0.59, 0.21], [deg(44), 0, 0]);
      });
      // Angled footplate flush under soles & Achilles roller cleanly behind lower calves
      addBox(equipGroup, 0.46, 0.045, 0.24, frameMat, [0, 0.142, -0.518], [deg(46), 0, 0]);
      addCyl(equipGroup, 0.042, 0.042, 0.46, padMat, [0, 0.36, -0.49], [0, 0, Math.PI / 2]);
    } else if (type === "cable_lat") {
      addBox(equipGroup, 0.34, 0.07, 0.42, padMat, [0, 0.45, -0.05]);
      addBox(equipGroup, 0.06, 0.43, 0.06, frameMat, [0, 0.215, -0.05]);
      // Thigh hold-down roller resting snugly ON TOP of thighs (y = 0.655, bottom = 0.610) — locks legs down!
      addBox(equipGroup, 0.05, 0.64, 0.05, frameMat, [0, 0.32, 0.22]);
      addCyl(equipGroup, 0.045, 0.045, 0.46, padMat, [0, 0.655, 0.22], [0, 0, Math.PI / 2]);
      addBox(equipGroup, 0.10, 2.25, 0.12, frameMat, [0, 1.125, 0.62]);
      addBox(equipGroup, 0.10, 0.08, 0.68, frameMat, [0, 2.22, 0.32]);
      addBox(equipGroup, 0.46, 0.04, 1.00, frameMat, [0, 0.02, 0.26]);
      dynamicProps.cableAnchor = new V3(0, 2.18, 0.06);
      dynamicProps.cable = createCableLine();
      dynamicProps.bar = makeShadowMesh(new THREE.CylinderGeometry(0.015, 0.015, 1.05, 12), metalMat);
      equipGroup.add(dynamicProps.bar);
    } else if (type === "cable_low_row") {
      addBox(equipGroup, 0.34, 0.07, 0.82, padMat, [0, 0.44, -0.18]);
      addBox(equipGroup, 0.06, 0.42, 0.06, frameMat, [0, 0.21, -0.40]);
      addBox(equipGroup, 0.06, 0.42, 0.06, frameMat, [0, 0.21, 0.12]);
      // Twin steel footplates angled +18deg (EXACTLY parallel to -72deg soles!) so entire sole sits flush
      addBox(equipGroup, 0.06, 0.34, 0.06, frameMat, [0, 0.17, 0.72]);
      addBox(equipGroup, 0.48, 0.05, 0.06, frameMat, [0, 0.34, 0.72]);
      [-0.16, 0.16].forEach(function (x) {
        addBox(equipGroup, 0.15, 0.30, 0.04, frameMat, [x, 0.42, 0.68], [deg(18), 0, 0]);
      });
      addBox(equipGroup, 0.10, 1.85, 0.12, frameMat, [0, 0.925, 0.92]);
      addBox(equipGroup, 0.46, 0.04, 1.55, frameMat, [0, 0.02, 0.22]);
      dynamicProps.cableAnchor = new V3(0, 0.56, 0.86);
      dynamicProps.cable = createCableLine();
      dynamicProps.bar = makeShadowMesh(new THREE.CylinderGeometry(0.016, 0.016, 0.24, 12), metalMat);
      equipGroup.add(dynamicProps.bar);
    } else if (type === "cable_crossover") {
      // Commercial cable crossover frame with twin weight stacks, pulleys & D-ring stirrup handles
      [-1.26, 1.26].forEach(function (x) {
        buildWeightStackTower(x, -0.08, 2.24);
        addCyl(equipGroup, 0.055, 0.055, 0.034, metalDarkMat, [x - Math.sign(x) * 0.12, 1.94, -0.05], [Math.PI / 2, 0, 0]);
      });
      addBox(equipGroup, 2.66, 0.08, 0.09, frameMat, [0, 2.24, -0.08]);
      dynamicProps.cableAnchorL = new V3(1.14, 1.94, -0.05);
      dynamicProps.cableAnchorR = new V3(-1.14, 1.94, -0.05);
      dynamicProps.cableL = createCableLine();
      dynamicProps.cableR = createCableLine();
      function buildDHandle() {
        var hg = new THREE.Group();
        // Textured grip cylinder along local X, stirrup straps converging along +Y to steel D-ring at y = 0.11
        addCyl(hg, 0.017, 0.017, 0.13, metalDarkMat, [0, 0, 0], [0, 0, Math.PI / 2]);
        addBox(hg, 0.010, 0.115, 0.016, plateMat, [0.042, 0.052, 0], [0, 0, deg(26)]);
        addBox(hg, 0.010, 0.115, 0.016, plateMat, [-0.042, 0.052, 0], [0, 0, deg(-26)]);
        addCyl(hg, 0.018, 0.018, 0.012, metalMat, [0, 0.112, 0], [Math.PI / 2, 0, 0]);
        return hg;
      }
      dynamicProps.dHandleL = buildDHandle();
      dynamicProps.dHandleR = buildDHandle();
      equipGroup.add(dynamicProps.dHandleL);
      equipGroup.add(dynamicProps.dHandleR);
    } else if (type === "cable_high_rope" || type === "cable_high_single") {
      // Full high-pulley cable tower with weight stack + braided tricep/crunch rope with rubber end-stoppers
      buildWeightStackTower(0, 0.82, 2.18);
      addBox(equipGroup, 0.08, 0.07, 0.34, frameMat, [0, 2.16, 0.68]);
      addCyl(equipGroup, 0.055, 0.055, 0.036, metalDarkMat, [0, 2.10, 0.56], [0, 0, Math.PI / 2]);
      dynamicProps.cableAnchor = new V3(0, 2.08, 0.56);
      dynamicProps.cable = createCableLine();
      // Metal carabiner/hub + twin thick black braided ropes + rubber end bells
      var hub = makeShadowMesh(new THREE.CylinderGeometry(0.020, 0.026, 0.055, 12), metalMat);
      equipGroup.add(hub);
      dynamicProps.ropeHub = hub;
      dynamicProps.ropeL = makeShadowMesh(new THREE.CylinderGeometry(0.017, 0.017, 1.0, 10), plateMat);
      dynamicProps.ropeR = makeShadowMesh(new THREE.CylinderGeometry(0.017, 0.017, 1.0, 10), plateMat);
      equipGroup.add(dynamicProps.ropeL); equipGroup.add(dynamicProps.ropeR);
      dynamicProps.ropeStopL = makeShadowMesh(new THREE.CylinderGeometry(0.036, 0.032, 0.036, 14), metalDarkMat);
      dynamicProps.ropeStopR = makeShadowMesh(new THREE.CylinderGeometry(0.036, 0.032, 0.036, 14), metalDarkMat);
      equipGroup.add(dynamicProps.ropeStopL); equipGroup.add(dynamicProps.ropeStopR);
    } else if (type === "cable_high_bar") {
      // Full high-pulley cable tower with weight stack + straight metal pushdown bar with end caps
      buildWeightStackTower(0, 0.82, 2.18);
      addBox(equipGroup, 0.08, 0.07, 0.34, frameMat, [0, 2.16, 0.68]);
      addCyl(equipGroup, 0.055, 0.055, 0.036, metalDarkMat, [0, 2.10, 0.56], [0, 0, Math.PI / 2]);
      dynamicProps.cableAnchor = new V3(0, 2.08, 0.56);
      dynamicProps.cable = createCableLine();
      var barGrp = new THREE.Group();
      addCyl(barGrp, 0.015, 0.015, 0.50, metalMat, [0, 0, 0]);
      addCyl(barGrp, 0.019, 0.019, 0.14, metalDarkMat, [0, 0.14, 0]);
      addCyl(barGrp, 0.019, 0.019, 0.14, metalDarkMat, [0, -0.14, 0]);
      addCyl(barGrp, 0.028, 0.028, 0.018, plateMat, [0, 0.25, 0]);
      addCyl(barGrp, 0.028, 0.028, 0.018, plateMat, [0, -0.25, 0]);
      equipGroup.add(barGrp);
      dynamicProps.bar = barGrp;
    } else if (type === "cable_low_single") {
      addBox(equipGroup, 0.12, 2.00, 0.16, frameMat, [0, 1.00, 0.66]);
      addBox(equipGroup, 0.44, 0.04, 0.56, frameMat, [0, 0.02, 0.60]);
      dynamicProps.cableAnchor = new V3(0, 0.18, 0.58);
      dynamicProps.cable = createCableLine();
      dynamicProps.bar = makeShadowMesh(new THREE.CylinderGeometry(0.015, 0.015, 0.48, 12), metalMat);
      equipGroup.add(dynamicProps.bar);
    }
  }

  var lastAudit = null;

  // ------------------------------------------------------------------ Pose Application
  function applyPose(pose) {
    var pPos = pose.pelvisPos || [0, 0.93, 0];
    var pRot = pose.pelvisRot || [0, 0, 0];
    rig.pelvis.position.set(pPos[0], pPos[1], pPos[2]);
    rig.pelvis.rotation.set(pRot[0], pRot[1], pRot[2], "YXZ");

    var sFlex = pose.spineFlex || 0;
    var sTwist = pose.spineTwist || 0;
    var sSide = pose.spineSide || 0;
    rig.abdomen.rotation.set(sFlex * 0.45, sTwist * 0.45, sSide * 0.5, "YXZ");
    rig.chest.rotation.set(sFlex * 0.55, sTwist * 0.55, sSide * 0.5, "YXZ");

    var shrug = pose.shoulderShrug || 0;
    rig.shoulderGirdle.position.y = PROPS.chestLen - 0.03 + shrug;
    rig.headGroup.rotation.set(pose.headPitch || 0, pose.headYaw || 0, 0, "YXZ");

    athleteRoot.updateMatrixWorld(true);

    var pelvisQuat = new Q4(); rig.pelvis.getWorldQuaternion(pelvisQuat);
    var bodyFwd = FWD.clone().applyQuaternion(pelvisQuat);
    var chestQuat = new Q4(); rig.chest.getWorldQuaternion(chestQuat);
    var chestFwd = FWD.clone().applyQuaternion(chestQuat);

    // Legs 2-Bone IK
    var hipL = new V3(); rig.hipAnchorL.getWorldPosition(hipL);
    var hipR = new V3(); rig.hipAnchorR.getWorldPosition(hipR);
    var footPosL = v3(pose.footL || [0.13, PROPS.ankleH, 0]);
    var footPosR = v3(pose.footR || [-0.13, PROPS.ankleH, 0]);
    var kneePoleL = pose.kneePoleL
      ? v3(pose.kneePoleL)
      : hipL.clone().lerp(footPosL, 0.5).addScaledVector(bodyFwd, 0.65).add(new V3(0.10, 0, 0));
    var kneePoleR = pose.kneePoleR
      ? v3(pose.kneePoleR)
      : hipR.clone().lerp(footPosR, 0.5).addScaledVector(bodyFwd, 0.65).add(new V3(-0.10, 0, 0));

    var ikLegL = solveTwoBoneIK(hipL, footPosL, PROPS.thighLen, PROPS.shinLen, kneePoleL);
    var ikLegR = solveTwoBoneIK(hipR, footPosR, PROPS.thighLen, PROPS.shinLen, kneePoleR);

    var kneeDirL = new V3().subVectors(ikLegL.mid, hipL.clone().lerp(ikLegL.end, 0.5));
    if (kneeDirL.lengthSq() < 1e-5) kneeDirL.copy(bodyFwd);
    var kneeDirR = new V3().subVectors(ikLegR.mid, hipR.clone().lerp(ikLegR.end, 0.5));
    if (kneeDirR.lengthSq() < 1e-5) kneeDirR.copy(bodyFwd);

    orientSegment(rig.thighL, hipL, ikLegL.mid, kneeDirL);
    orientSegment(rig.shinL, ikLegL.mid, ikLegL.end, kneeDirL);
    orientSegment(rig.thighR, hipR, ikLegR.mid, kneeDirR);
    orientSegment(rig.shinR, ikLegR.mid, ikLegR.end, kneeDirR);

    rig.footL.position.copy(ikLegL.end);
    rig.footR.position.copy(ikLegR.end);
    var fpL = pose.footRotL || [0, 0.10, 0];
    var fpR = pose.footRotR || [0, -0.10, 0];
    rig.footL.rotation.set(fpL[0], fpL[1], fpL[2], "YXZ");
    rig.footR.rotation.set(fpR[0], fpR[1], fpR[2], "YXZ");

    // Arms 2-Bone IK
    var shL = new V3(); rig.shoulderL.getWorldPosition(shL);
    var shR = new V3(); rig.shoulderR.getWorldPosition(shR);
    var handPosL = v3(pose.handL || [0.25, 0.88, 0.05]);
    var handPosR = v3(pose.handR || [-0.25, 0.88, 0.05]);
    var elbowPoleL = pose.elbowPoleL
      ? v3(pose.elbowPoleL)
      : shL.clone().lerp(handPosL, 0.5).addScaledVector(chestFwd, -0.5).add(new V3(0.28, -0.20, 0));
    var elbowPoleR = pose.elbowPoleR
      ? v3(pose.elbowPoleR)
      : shR.clone().lerp(handPosR, 0.5).addScaledVector(chestFwd, -0.5).add(new V3(-0.28, -0.20, 0));

    // For flat open palms, solve IK to the wrist cap (forearmLen - 0.034) so palm sole sits EXACTLY at handPos.y - 0.026!
    var fLenL = pose.flatHandL ? (PROPS.forearmLen - 0.034) : PROPS.forearmLen;
    var fLenR = pose.flatHandR ? (PROPS.forearmLen - 0.034) : PROPS.forearmLen;
    var ikArmL = solveTwoBoneIK(shL, handPosL, PROPS.upperArmLen, fLenL, elbowPoleL);
    var ikArmR = solveTwoBoneIK(shR, handPosR, PROPS.upperArmLen, fLenR, elbowPoleR);

    var armFwdL = new V3().subVectors(shL.clone().lerp(ikArmL.end, 0.5), ikArmL.mid);
    if (armFwdL.lengthSq() < 1e-5) armFwdL.copy(chestFwd);
    var armFwdR = new V3().subVectors(shR.clone().lerp(ikArmR.end, 0.5), ikArmR.mid);
    if (armFwdR.lengthSq() < 1e-5) armFwdR.copy(chestFwd);

    orientSegment(rig.upperArmL, shL, ikArmL.mid, armFwdL);
    orientSegment(rig.forearmL, ikArmL.mid, ikArmL.end, armFwdL);
    orientSegment(rig.upperArmR, shR, ikArmR.mid, armFwdR);
    orientSegment(rig.forearmR, ikArmR.mid, ikArmR.end, armFwdR);

    // Orient hands: flat open palms on floor/bench, continuous bar alignment (no 180deg flip!), or manual twist
    function setHandPose(forearmObj, elbowPos, handPos, isFlat, barMode, pitch, twist) {
      var handObj = forearmObj.userData.hand;
      if (!handObj) return;
      if (handObj.userData.fistGroup) handObj.userData.fistGroup.visible = !isFlat;
      if (handObj.userData.flatGroup) handObj.userData.flatGroup.visible = !!isFlat;
      // Anchor flat palm directly at forearm wrist cap (L - 0.034) so hand NEVER detaches from wrist!
      handObj.position.set(0, isFlat ? (PROPS.forearmLen - 0.034) : PROPS.forearmLen, 0);
      if (isFlat) {
        // Keep open palm strictly horizontal on floor/bench regardless of forearm angle
        handObj.quaternion.copy(forearmObj.quaternion.clone().invert());
        return;
      }
      if (barMode) {
        var yWorld = new V3().subVectors(handPos, elbowPos);
        yWorld.x = 0; // project onto YZ plane perpendicular to X bar
        if (yWorld.lengthSq() < 1e-5) yWorld.set(0, 1, 0);
        yWorld.normalize();
        // Continuous handed basis with zero sudden sign flips across horizontal
        var xWorld = new V3(barMode === "overhand" ? 1 : -1, 0, 0);
        var zWorld = new V3().crossVectors(xWorld, yWorld).normalize();
        var targetWorldQ = new Q4().setFromRotationMatrix(new THREE.Matrix4().makeBasis(xWorld, yWorld, zWorld));
        var parentInvQ = forearmObj.quaternion.clone().invert();
        handObj.quaternion.copy(parentInvQ.multiply(targetWorldQ));
        return;
      }
      handObj.rotation.set(pitch || 0, twist || 0, 0);
    }

    setHandPose(rig.forearmL, ikArmL.mid, ikArmL.end, pose.flatHandL, pose.handAlignBar, pose.handPitchL, pose.handTwistL);
    setHandPose(rig.forearmR, ikArmR.mid, ikArmR.end, pose.flatHandR, pose.handAlignBar, pose.handPitchR, pose.handTwistR);

    updateDynamicEquipment(pose, ikArmL.end, ikArmR.end, ikLegL, ikLegR, shL, shR);

    var chestW = new V3(); rig.chest.getWorldPosition(chestW);
    var headW = new V3(); rig.headGroup.getWorldPosition(headW);
    var chestQ = new Q4(); rig.chest.getWorldQuaternion(chestQ);
    var pelvisW = new V3(); rig.pelvis.getWorldPosition(pelvisW);
    var abdW = new V3(); rig.abdomen.getWorldPosition(abdW);
    lastAudit = {
      pelvis: pelvisW.toArray(), abdomen: abdW.toArray(), chest: chestW.toArray(),
      chestUp: UP.clone().applyQuaternion(chestQ).toArray(),
      chestFwd: FWD.clone().applyQuaternion(chestQ).toArray(),
      chestRight: new V3(1, 0, 0).applyQuaternion(chestQ).toArray(),
      head: headW.clone().addScaledVector(UP.clone().applyQuaternion(chestQ), 0.14).toArray(),
      shL: shL.toArray(), elbL: ikArmL.mid.toArray(), handL: ikArmL.end.toArray(), targetHandL: handPosL.toArray(),
      shR: shR.toArray(), elbR: ikArmR.mid.toArray(), handR: ikArmR.end.toArray(), targetHandR: handPosR.toArray(),
      hipL: hipL.toArray(), kneeL: ikLegL.mid.toArray(), footL: ikLegL.end.toArray(), targetFootL: footPosL.toArray(),
      hipR: hipR.toArray(), kneeR: ikLegR.mid.toArray(), footR: ikLegR.end.toArray(), targetFootR: footPosR.toArray(),
      equipment: activeEquipment,
      barbell: dynamicProps.barbell ? {
        pos: dynamicProps.barbell.position.toArray(),
        axis: new V3(1, 0, 0).applyQuaternion(dynamicProps.barbell.quaternion).toArray(),
        plateR: activeEquipment === "barbell_small" || activeEquipment === "barbell_bench_flat" ? 0.15 : 0.21
      } : null,
      dbL: dynamicProps.dbL ? {
        pos: dynamicProps.dbL.position.toArray(),
        axis: new V3(1, 0, 0).applyQuaternion(dynamicProps.dbL.quaternion).toArray()
      } : null,
      dbR: dynamicProps.dbR ? {
        pos: dynamicProps.dbR.position.toArray(),
        axis: new V3(1, 0, 0).applyQuaternion(dynamicProps.dbR.quaternion).toArray()
      } : null,
      dbSingle: dynamicProps.dbSingle ? {
        pos: dynamicProps.dbSingle.position.toArray(),
        axis: new V3(1, 0, 0).applyQuaternion(dynamicProps.dbSingle.quaternion).toArray()
      } : null
    };
  }

  function updateDynamicEquipment(pose, handL, handR, ikLegL, ikLegR, shL, shR) {
    if (dynamicProps.barbell) {
      if (pose.barbellPos) {
        dynamicProps.barbell.position.set(pose.barbellPos[0], pose.barbellPos[1], pose.barbellPos[2]);
        dynamicProps.barbell.rotation.set(0, 0, 0);
      } else {
        var mid = handL.clone().add(handR).multiplyScalar(0.5);
        var axis = new V3().subVectors(handL, handR);
        if (axis.lengthSq() < 1e-5) axis.set(1, 0, 0);
        axis.normalize();
        dynamicProps.barbell.position.copy(mid);
        dynamicProps.barbell.quaternion.setFromUnitVectors(new V3(1, 0, 0), axis);
      }
    }

    if (dynamicProps.dbL) {
      dynamicProps.dbL.position.copy(handL);
      var rL = pose.dbRotL || [0, 0, 0];
      dynamicProps.dbL.rotation.set(rL[0], rL[1], rL[2]);
    }
    if (dynamicProps.dbR) {
      dynamicProps.dbR.position.copy(handR);
      var rR = pose.dbRotR || [0, 0, 0];
      dynamicProps.dbR.rotation.set(rR[0], rR[1], rR[2]);
    }
    if (dynamicProps.dbSingle) {
      var m = handL.clone().add(handR).multiplyScalar(0.5);
      if (pose.dbSingleOffset) {
        m.x += pose.dbSingleOffset[0];
        m.y += pose.dbSingleOffset[1];
        m.z += pose.dbSingleOffset[2];
      }
      dynamicProps.dbSingle.position.copy(m);
      var rS = pose.dbRotSingle || [0, 0, Math.PI / 2];
      dynamicProps.dbSingle.rotation.set(rS[0], rS[1], rS[2]);
    }

    if (dynamicProps.sled) {
      var footMid = ikLegL.end.clone().add(ikLegR.end).multiplyScalar(0.5);
      var sOff = pose.sledOffset || [0, 0.115, 0.120];
      dynamicProps.sled.position.set(0, footMid.y + sOff[1], footMid.z + sOff[2]);
    }

    if (dynamicProps.roller) {
      var rFrac = activeEquipment === "leg_curl_machine" ? 0.85 : 0.80;
      var shinMidL = ikLegL.mid.clone().lerp(ikLegL.end, rFrac);
      var shinMidR = ikLegR.mid.clone().lerp(ikLegR.end, rFrac);
      var rMid = shinMidL.add(shinMidR).multiplyScalar(0.5);
      var off = pose.rollerOffset || [0, 0.06, 0];
      dynamicProps.roller.position.set(0, rMid.y + off[1], rMid.z + off[2]);
      if (dynamicProps.rollerPivot && dynamicProps.rollerArmL && dynamicProps.rollerArmR) {
        var piv = dynamicProps.rollerPivot;
        var rp = dynamicProps.roller.position;
        updateCableLine(dynamicProps.rollerArmL, new V3(0.24, piv.y, piv.z), new V3(0.24, rp.y, rp.z));
        updateCableLine(dynamicProps.rollerArmR, new V3(-0.24, piv.y, piv.z), new V3(-0.24, rp.y, rp.z));
      }
    }

    if (dynamicProps.calfPad) {
      if (activeEquipment === "calf_seated_machine") {
        var kMid = ikLegL.mid.clone().add(ikLegR.mid).multiplyScalar(0.5);
        var padPos = new V3(0, kMid.y + 0.08, kMid.z - 0.02);
        dynamicProps.calfPad.position.copy(padPos);
        if (dynamicProps.calfLever && dynamicProps.calfPivot) {
          var dir = new V3().subVectors(dynamicProps.calfPivot, padPos).normalize();
          var tipPos = dynamicProps.calfPivot.clone().addScaledVector(dir, 0.22);
          updateCableLine(dynamicProps.calfLever, padPos, tipPos);
          if (dynamicProps.calfPlate) {
            dynamicProps.calfPlate.position.copy(tipPos);
          }
        }
      } else if (activeEquipment === "calf_standing_machine") {
        var sMid = shL.clone().add(shR).multiplyScalar(0.5);
        dynamicProps.calfPad.position.set(0, sMid.y + 0.08, sMid.z);
      }
    }

    if (dynamicProps.handleL && dynamicProps.handleR) {
      dynamicProps.handleL.position.copy(handL);
      dynamicProps.handleR.position.copy(handR);
      if (dynamicProps.cpArmTopL && dynamicProps.cpArmTopR) {
        // Commercial chest press articulated L-arms: outer boom from overhead pivot + short inward crossbar to grip
        var elbowOutL = new V3(0.46, handL.y, handL.z);
        var elbowOutR = new V3(-0.46, handR.y, handR.z);
        updateCableLine(dynamicProps.cpArmTopL, new V3(0.46, 1.56, -0.26), elbowOutL);
        updateCableLine(dynamicProps.cpArmTopR, new V3(-0.46, 1.56, -0.26), elbowOutR);
        updateCableLine(dynamicProps.cpArmInL, elbowOutL, handL);
        updateCableLine(dynamicProps.cpArmInR, elbowOutR, handR);
      }
      if (dynamicProps.lrArmTopL && dynamicProps.lrArmTopR) {
        // Commercial Hammer-Strength plate-loaded lever row: twin overhead-pivoted arms + moving weight plates
        var pivL = new V3(0.35, 1.36, 0.56);
        var pivR = new V3(-0.35, 1.36, 0.56);
        var outL = new V3(0.35, handL.y, handL.z);
        var outR = new V3(-0.35, handR.y, handR.z);
        updateCableLine(dynamicProps.lrArmTopL, pivL, outL);
        updateCableLine(dynamicProps.lrArmTopR, pivR, outR);
        updateCableLine(dynamicProps.lrArmInL, outL, handL);
        updateCableLine(dynamicProps.lrArmInR, outR, handR);
        if (dynamicProps.lrPlateL && dynamicProps.lrPlateR) {
          var pMidL = pivL.clone().lerp(outL, 0.56);
          var pMidR = pivR.clone().lerp(outR, 0.56);
          dynamicProps.lrPlateL.position.copy(pMidL);
          dynamicProps.lrPlateR.position.copy(pMidR);
        }
      }
      if (dynamicProps.armL && dynamicProps.armR) {
        var anchorX = 0.32;
        var anchorY = 1.04;
        var anchorZ = activeEquipment === "lever_row_machine" ? 0.56 : -0.44;
        updateCableLine(dynamicProps.armL, new V3(anchorX, anchorY, anchorZ), handL);
        updateCableLine(dynamicProps.armR, new V3(-anchorX, anchorY, anchorZ), handR);
      }
      if (dynamicProps.pecTopL && dynamicProps.pecTopR) {
        // Commercial pec deck: overhead swing boom from cam hub + vertical drop tube to vertical grip
        var topDropL = new V3(handL.x, 1.66, handL.z);
        var topDropR = new V3(handR.x, 1.66, handR.z);
        updateCableLine(dynamicProps.pecTopL, new V3(0.38, 1.66, -0.14), topDropL);
        updateCableLine(dynamicProps.pecTopR, new V3(-0.38, 1.66, -0.14), topDropR);
        updateCableLine(dynamicProps.pecDropL, topDropL, new V3(handL.x, handL.y + 0.13, handL.z));
        updateCableLine(dynamicProps.pecDropR, topDropR, new V3(handR.x, handR.y + 0.13, handR.z));
      }
    }

    if (dynamicProps.ropeHub && dynamicProps.ropeL && dynamicProps.ropeR && dynamicProps.cableAnchor) {
      var rMid = handL.clone().add(handR).multiplyScalar(0.5);
      var toAnc = new V3().subVectors(dynamicProps.cableAnchor, rMid);
      if (toAnc.lengthSq() < 1e-5) toAnc.set(0, 1, 0);
      toAnc.normalize();
      var hubPos = rMid.clone().addScaledVector(toAnc, 0.24);
      dynamicProps.ropeHub.position.copy(hubPos);
      dynamicProps.ropeHub.quaternion.setFromUnitVectors(UP, toAnc);
      updateCableLine(dynamicProps.cable, dynamicProps.cableAnchor, hubPos);

      // Extend each braided rope slightly past each fist to its rubber end-stopper bell
      var dirL = new V3().subVectors(handL, hubPos);
      if (dirL.lengthSq() < 1e-5) dirL.set(0.5, -1, 0);
      dirL.normalize();
      var dirR = new V3().subVectors(handR, hubPos);
      if (dirR.lengthSq() < 1e-5) dirR.set(-0.5, -1, 0);
      dirR.normalize();
      var stopL = handL.clone().addScaledVector(dirL, 0.055);
      var stopR = handR.clone().addScaledVector(dirR, 0.055);
      updateCableLine(dynamicProps.ropeL, hubPos, stopL);
      updateCableLine(dynamicProps.ropeR, hubPos, stopR);
      if (dynamicProps.ropeStopL) {
        dynamicProps.ropeStopL.position.copy(stopL);
        dynamicProps.ropeStopL.quaternion.setFromUnitVectors(UP, dirL);
      }
      if (dynamicProps.ropeStopR) {
        dynamicProps.ropeStopR.position.copy(stopR);
        dynamicProps.ropeStopR.quaternion.setFromUnitVectors(UP, dirR);
      }
    } else if (dynamicProps.cable && dynamicProps.cableAnchor) {
      var barMid = handL.clone().add(handR).multiplyScalar(0.5);
      updateCableLine(dynamicProps.cable, dynamicProps.cableAnchor, barMid);
      if (dynamicProps.bar) {
        var bAxis = new V3().subVectors(handL, handR);
        if (bAxis.lengthSq() < 1e-5) bAxis.set(1, 0, 0);
        bAxis.normalize();
        dynamicProps.bar.position.copy(barMid);
        dynamicProps.bar.quaternion.setFromUnitVectors(UP, bAxis);
      }
    }

    if (dynamicProps.cableL && dynamicProps.cableR) {
      var ancL = dynamicProps.cableAnchorL || dynamicProps.cableAnchor;
      var ancR = dynamicProps.cableAnchorR || dynamicProps.cableAnchor;
      var attachL = handL;
      var attachR = handR;
      if (dynamicProps.dHandleL && ancL) {
        var dDirL = new V3().subVectors(ancL, handL);
        if (dDirL.lengthSq() < 1e-5) dDirL.set(1, 1, 0);
        dDirL.normalize();
        dynamicProps.dHandleL.position.copy(handL);
        dynamicProps.dHandleL.quaternion.setFromUnitVectors(UP, dDirL);
        attachL = handL.clone().addScaledVector(dDirL, 0.112);
      }
      if (dynamicProps.dHandleR && ancR) {
        var dDirR = new V3().subVectors(ancR, handR);
        if (dDirR.lengthSq() < 1e-5) dDirR.set(-1, 1, 0);
        dDirR.normalize();
        dynamicProps.dHandleR.position.copy(handR);
        dynamicProps.dHandleR.quaternion.setFromUnitVectors(UP, dDirR);
        attachR = handR.clone().addScaledVector(dDirR, 0.112);
      }
      if (ancL) updateCableLine(dynamicProps.cableL, ancL, attachL);
      if (ancR) updateCableLine(dynamicProps.cableR, ancR, attachR);
    }
  }

  // ------------------------------------------------------------------ Orbit Camera Controller
  var camState = {
    yaw: deg(36),
    pitch: deg(16),
    dist: 3.15,
    target: new V3(0, 0.95, 0),
    goalYaw: deg(36),
    goalPitch: deg(16),
    goalDist: 3.15,
    goalTarget: new V3(0, 0.95, 0)
  };

  function updateCamera(dt) {
    var k = 1 - Math.exp(-10 * dt);
    camState.yaw = lerp(camState.yaw, camState.goalYaw, k);
    camState.pitch = lerp(camState.pitch, camState.goalPitch, k);
    camState.dist = lerp(camState.dist, camState.goalDist, k);
    camState.target.lerp(camState.goalTarget, k);

    var cp = Math.cos(camState.pitch);
    var sp = Math.sin(camState.pitch);
    var sy = Math.sin(camState.yaw);
    var cy = Math.cos(camState.yaw);
    camera.position.set(
      camState.target.x + camState.dist * cp * sy,
      camState.target.y + camState.dist * sp,
      camState.target.z + camState.dist * cp * cy
    );
    camera.lookAt(camState.target);
  }

  var pointers = new Map();
  var prevPinchDist = 0;

  canvas.addEventListener("pointerdown", function (e) {
    canvas.setPointerCapture(e.pointerId);
    pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (pointers.size === 2) {
      var pts = Array.from(pointers.values());
      prevPinchDist = Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y);
    }
  });

  canvas.addEventListener("pointermove", function (e) {
    if (!pointers.has(e.pointerId)) return;
    var prev = pointers.get(e.pointerId);
    var dx = e.clientX - prev.x;
    var dy = e.clientY - prev.y;
    pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });

    if (pointers.size === 1) {
      camState.goalYaw -= dx * 0.0085;
      camState.goalPitch = clamp(camState.goalPitch + dy * 0.0065, deg(-8), deg(68));
    } else if (pointers.size === 2) {
      var pts = Array.from(pointers.values());
      var d = Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y);
      if (prevPinchDist > 0) {
        var ratio = prevPinchDist / Math.max(d, 10);
        camState.goalDist = clamp(camState.goalDist * ratio, 1.5, 5.4);
      }
      prevPinchDist = d;
    }
  });

  function releasePointer(e) {
    pointers.delete(e.pointerId);
    if (pointers.size < 2) prevPinchDist = 0;
  }
  canvas.addEventListener("pointerup", releasePointer);
  canvas.addEventListener("pointercancel", releasePointer);
  canvas.addEventListener("wheel", function (e) {
    e.preventDefault();
    camState.goalDist = clamp(camState.goalDist * (1 + e.deltaY * 0.001), 1.5, 5.4);
  }, { passive: false });

  // ------------------------------------------------------------------ Playback & Mistake Engine
  var currentExercise = null;
  var activeVariant = null;
  var playing = true;
  var speed = 1.0;
  var progress = 0.0;
  var lastReportedPhase = -1;
  var lastBridgeTime = 0;

  function evaluateExercise(ex, t) {
    var mistakeMods = window.GIGA_MISTAKE_MODS || {};
    var mod = activeMistake && mistakeMods[activeMistake.type];
    var effectiveT = t;
    var pose;
    if (mod && typeof mod.evalPose === "function") {
      pose = mod.evalPose(ex, effectiveT, activeVariant);
    } else {
      pose = ex.poseAt(effectiveT, activeVariant);
    }
    if (mod && typeof mod.mutate === "function") {
      pose = mod.mutate(pose, effectiveT, ex);
    }
    return pose;
  }

  function getPhaseInfo(ex, t) {
    if (activeMistake) {
      return {
        index: 99,
        title: "Ошибка · " + (activeMistake.title || ""),
        cue: activeMistake.cue || "",
        activation: 0.55 + 0.45 * Math.sin(t * Math.PI * 2) * Math.sin(t * Math.PI * 2)
      };
    }
    var phases = ex.phases || [];
    if (phases.length === 0) return { index: 0, title: "", cue: "", activation: 0.6 };
    for (var i = phases.length - 1; i >= 0; i--) {
      if (t >= phases[i].t) {
        return {
          index: i,
          title: phases[i].title || "",
          cue: phases[i].cue || "",
          activation: typeof phases[i].activation === "number" ? phases[i].activation : 0.6
        };
      }
    }
    return { index: 0, title: phases[0].title || "", cue: phases[0].cue || "", activation: phases[0].activation || 0.5 };
  }

  function applyCurrentFrame(forceBridge) {
    if (!currentExercise) return;
    var pose = evaluateExercise(currentExercise, progress);
    applyPose(pose);

    var info = getPhaseInfo(currentExercise, progress);
    updateMuscleColors(info.activation);

    var now = performance.now();
    if (forceBridge || info.index !== lastReportedPhase || now - lastBridgeTime > 90) {
      lastReportedPhase = info.index;
      lastBridgeTime = now;
      try {
        if (window.AndroidBridge && window.AndroidBridge.onPhaseChanged) {
          window.AndroidBridge.onPhaseChanged(info.index, info.title, info.cue, progress);
        }
      } catch (_) {}
    }
  }

  function setCameraFromPreset(preset, immediate) {
    var cam = (currentExercise && currentExercise.camera) || {};
    var baseDist = cam.dist || 3.15;
    var baseTarget = cam.target || [0, 0.96, 0];
    var defaultYaw = typeof cam.yaw === "number" ? deg(cam.yaw) : deg(38);
    var defaultPitch = typeof cam.pitch === "number" ? deg(cam.pitch) : deg(15);

    camState.goalTarget.set(baseTarget[0], baseTarget[1], baseTarget[2]);
    camState.goalDist = baseDist;
    if (preset === "front") {
      camState.goalYaw = deg(0);
      camState.goalPitch = deg(10);
    } else if (preset === "side") {
      camState.goalYaw = deg(88);
      camState.goalPitch = deg(8);
    } else if (preset === "back") {
      camState.goalYaw = deg(180);
      camState.goalPitch = deg(12);
    } else {
      camState.goalYaw = defaultYaw;
      camState.goalPitch = defaultPitch;
    }
    if (immediate) {
      camState.yaw = camState.goalYaw;
      camState.pitch = camState.goalPitch;
      camState.dist = camState.goalDist;
      camState.target.copy(camState.goalTarget);
      updateCamera(1);
      renderer.render(scene, camera);
    }
  }

  function getVariantSpec(ex, variantId) {
    if (!ex || !ex.variants || !ex.variants.length) return null;
    for (var i = 0; i < ex.variants.length; i++) {
      if (ex.variants[i].id === variantId) return ex.variants[i];
    }
    return ex.variants[0];
  }

  function loadExercise(slug, variantId) {
    var lib = window.GIGA_EXERCISES || {};
    var ex = lib[slug];
    if (!ex) {
      reportError("Unknown exercise slug: " + slug);
      return false;
    }
    currentExercise = ex;
    activePrimary = ex.primaryMuscles || [];
    activeSecondary = ex.secondaryMuscles || [];
    activeMistake = null;
    var vSpec = getVariantSpec(ex, variantId);
    activeVariant = vSpec ? vSpec.id : null;
    buildEquipment((vSpec && vSpec.equipment) || ex.equipment || "none");
    progress = 0.0;
    lastReportedPhase = -1;
    setCameraFromPreset("quarter");
    camState.yaw = camState.goalYaw;
    camState.pitch = camState.goalPitch;
    camState.dist = camState.goalDist;
    camState.target.copy(camState.goalTarget);
    applyCurrentFrame(true);
    return true;
  }

  function setVariant(variantId) {
    if (!currentExercise) return;
    var vSpec = getVariantSpec(currentExercise, variantId);
    if (!vSpec || vSpec.id === activeVariant) return;
    activeVariant = vSpec.id;
    buildEquipment(vSpec.equipment || currentExercise.equipment || "none");
    applyCurrentFrame(true);
  }

  function setMistake(mistakeId) {
    if (!currentExercise || !mistakeId) {
      activeMistake = null;
      lastReportedPhase = -1;
      applyCurrentFrame(true);
      return;
    }
    var list = currentExercise.mistakes || [];
    var found = null;
    for (var i = 0; i < list.length; i++) {
      if (list[i].id === mistakeId) { found = list[i]; break; }
    }
    activeMistake = found;
    lastReportedPhase = -1;
    applyCurrentFrame(true);
  }

  // ------------------------------------------------------------------ Resize & Main Loop
  var lastViewportW = 0;
  var lastViewportH = 0;
  function handleResize(force) {
    var w = Math.round(captureMode
      ? (canvas.clientWidth || 420)
      : (canvas.clientWidth || window.innerWidth || document.documentElement.clientWidth || 0));
    var h = Math.round(captureMode
      ? (canvas.clientHeight || 320)
      : (canvas.clientHeight || window.innerHeight || document.documentElement.clientHeight || 0));
    if (w < 2 || h < 2) return;
    if (!force && w === lastViewportW && h === lastViewportH) return;
    lastViewportW = w;
    lastViewportH = h;
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
    if (currentExercise) renderer.render(scene, camera);
  }
  window.addEventListener("resize", function () { handleResize(true); });
  if (typeof ResizeObserver !== "undefined") {
    try {
      new ResizeObserver(function () { handleResize(false); }).observe(canvas);
    } catch (_) {}
  }
  handleResize(true);

  var lastTime = performance.now();
  function animate(now) {
    requestAnimationFrame(animate);
    handleResize(false);
    var dt = Math.min(0.05, Math.max(0.0, (now - lastTime) / 1000));
    lastTime = now;

    if (currentExercise && playing) {
      var duration = currentExercise.durationSec || 3.6;
      progress = (progress + (dt * speed) / duration) % 1.0;
      applyCurrentFrame(false);
    }
    updateCamera(dt);
    renderer.render(scene, camera);
  }
  requestAnimationFrame(animate);

  // ------------------------------------------------------------------ Public Bridge API
  window.Giga3D = {
    loadExercise: loadExercise,
    resize: function () { handleResize(true); },
    setPlaying: function (flag) {
      playing = !!flag;
      applyCurrentFrame(true);
    },
    setSpeed: function (s) {
      var n = Number(s);
      if (isFinite(n) && n >= 0.25 && n <= 2.5) speed = n;
    },
    setProgress: function (t) {
      var n = Number(t);
      if (isFinite(n)) {
        progress = clamp(n, 0, 1);
        applyCurrentFrame(true);
      }
    },
    setCameraPreset: setCameraFromPreset,
    setShowMuscles: function (flag) {
      showMuscles = !!flag;
      applyCurrentFrame(true);
    },
    setMistake: setMistake,
    setVariant: setVariant,
    getVariants: function () {
      return (currentExercise && currentExercise.variants) ? currentExercise.variants : [];
    },
    setTheme: function (t) {
      if (!t || typeof t !== "object") return;
      if (typeof t.isDark === "boolean") theme.isDark = t.isDark;
      if (t.bg) theme.bg = t.bg;
      if (t.floor) theme.floor = t.floor;
      if (t.grid) theme.grid = t.grid;
      if (t.body) theme.body = t.body;
      if (t.joint) theme.joint = t.joint;
      if (t.accentPrimary) theme.accentPrimary = t.accentPrimary;
      if (t.accentSecondary) theme.accentSecondary = t.accentSecondary;
      applyThemeColors();
    },
    getSlugs: function () {
      return Object.keys(window.GIGA_EXERCISES || {});
    },
    getAuditState: function () {
      return lastAudit;
    }
  };

  try {
    var params = new URLSearchParams(window.location.search);
    var urlSlug = params.get("slug");
    if (urlSlug && window.GIGA_EXERCISES && window.GIGA_EXERCISES[urlSlug]) {
      loadExercise(urlSlug);
      var urlMistake = params.get("mistake");
      if (urlMistake) setMistake(urlMistake);
    }
  } catch (_) {}

  try {
    if (window.AndroidBridge && window.AndroidBridge.onReady) {
      window.AndroidBridge.onReady();
    }
  } catch (_) {}
})();
