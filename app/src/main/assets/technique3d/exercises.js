/* GigaGym 3D Exercise Library — 50 core exercises with biomechanical poses, poles & phase cues */
(function () {
  "use strict";

  var D = Math.PI / 180;
  function deg(a) { return a * D; }
  function clamp(v, lo, hi) { return v < lo ? lo : (v > hi ? hi : v); }
  function lerp(a, b, t) { return a + (b - a) * t; }
  function ease(t) {
    t = clamp(t, 0, 1);
    return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
  }

  /**
   * Maps normalized cycle time t in [0, 1) to realistic rep wave w in [0, 1]:
   * 0.00..0.44 eccentric/going to peak, 0.44..0.56 brief hold, 0.56..0.92 return, 0.92..1.00 reset pause.
   */
  function repWave(t) {
    if (t < 0.44) return ease(t / 0.44);
    if (t < 0.56) return 1.0;
    if (t < 0.92) return 1.0 - ease((t - 0.56) / 0.36);
    return 0.0;
  }

  function phasesEccCon(downTitle, downCue, bottomTitle, bottomCue, upTitle, upCue) {
    return [
      { t: 0.00, title: downTitle, cue: downCue, activation: 0.55 },
      { t: 0.44, title: bottomTitle, cue: bottomCue, activation: 1.00 },
      { t: 0.56, title: upTitle, cue: upCue, activation: 0.85 },
      { t: 0.92, title: "Исходное положение", cue: "Контроль корпуса, ровное дыхание", activation: 0.35 }
    ];
  }

  function phasesConEcc(pullTitle, pullCue, peakTitle, peakCue, downTitle, downCue) {
    return [
      { t: 0.00, title: pullTitle, cue: pullCue, activation: 0.82 },
      { t: 0.44, title: peakTitle, cue: peakCue, activation: 1.00 },
      { t: 0.56, title: downTitle, cue: downCue, activation: 0.50 },
      { t: 0.92, title: "Исходное положение", cue: "Пауза в растяжении без рывка", activation: 0.30 }
    ];
  }

  var EX = {};

  // ========================================================================= LEGS (1..12)

  // 1. Жим ногами
  EX.leg_press = {
    equipment: "leg_press",
    durationSec: 3.6,
    primaryMuscles: ["quads", "glutes"],
    secondaryMuscles: ["hamstrings", "calves"],
    camera: { yaw: 58, pitch: 15, dist: 3.35, target: [0, 0.80, 0.08] },
    phases: phasesEccCon(
      "Опускание платформы", "Вдох, колени идут по линии стоп",
      "Нижняя точка", "Таз и поясница плотно прижаты к спинке",
      "Жим платформы", "Выдох, не выпрямляй колени до замка"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = extended up at 45deg, 1 = knees bent toward chest
      var fy = lerp(1.08, 0.86, w);
      var fz = lerp(0.32, 0.10, w);
      return {
        pelvisPos: [0, 0.565, -0.24],
        pelvisRot: [deg(-42), 0, 0],
        headPitch: deg(24),
        footL: [0.16, fy, fz],
        footR: [-0.16, fy, fz],
        footRotL: [deg(-135), 0.05, 0],
        footRotR: [deg(-135), -0.05, 0],
        kneePoleL: [0.22, 1.05, -0.35],
        kneePoleR: [-0.22, 1.05, -0.35],
        handL: [0.27, 0.56, -0.22],
        handR: [-0.27, 0.56, -0.22],
        elbowPoleL: [0.40, 0.64, -0.52],
        elbowPoleR: [-0.40, 0.64, -0.52]
      };
    }
  };

  // 2. Присед со штангой на плечах
  EX.barbell_squat = {
    equipment: "barbell",
    durationSec: 3.8,
    primaryMuscles: ["quads", "glutes"],
    secondaryMuscles: ["hamstrings", "lower_back", "abs"],
    camera: { yaw: 44, pitch: 14, dist: 3.15, target: [0, 0.92, 0] },
    phases: phasesEccCon(
      "Опускание в присед", "Вдох, отводи таз назад, спина ровная",
      "Параллель бёдер", "Колени по линии стоп, пятки на полу",
      "Подъём вверх", "Выдох, толкайся всей стопой вверх"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var py = lerp(0.93, 0.54, w);
      var pz = lerp(0.0, -0.20, w);
      var pitch = deg(lerp(4, 30, w));
      // Exact upper-traps / shoulder shelf right behind neck: local (0, 0.56, -0.095)
      var barY = py + 0.56 * Math.cos(pitch) + 0.095 * Math.sin(pitch);
      var barZ = pz + 0.56 * Math.sin(pitch) - 0.095 * Math.cos(pitch);
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [pitch, 0, 0],
        headPitch: -pitch * 0.65,
        footL: [0.18, 0.08, 0.02],
        footR: [-0.18, 0.08, 0.02],
        footRotL: [0, deg(12), 0],
        footRotR: [0, deg(-12), 0],
        kneePoleL: [0.28, py, 0.55],
        kneePoleR: [-0.28, py, 0.55],
        handL: [0.39, barY, barZ],
        handR: [-0.39, barY, barZ],
        elbowPoleL: [0.46, barY - 0.34, barZ - 0.18],
        elbowPoleR: [-0.46, barY - 0.34, barZ - 0.18],
        handAlignBar: "overhand",
        barbellPos: [0, barY, barZ]
      };
    }
  };

  // 3. Гоблет-присед
  EX.goblet_squat = {
    equipment: "dumbbell_single",
    durationSec: 3.6,
    primaryMuscles: ["quads", "glutes"],
    secondaryMuscles: ["abs", "upper_back"],
    camera: { yaw: 38, pitch: 14, dist: 3.0, target: [0, 0.88, 0.04] },
    phases: phasesEccCon(
      "Опускание вниз", "Держи гантель у груди, корпус почти вертикально",
      "Глубокий присед", "Локти между коленей, спина прямая",
      "Подъём вверх", "Выдох, вставай за счёт бёдер и ягодиц"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var py = lerp(0.93, 0.50, w);
      var pz = lerp(0.0, -0.15, w);
      var pitch = deg(lerp(3, 18, w));
      var chestY = py + 0.39 * Math.cos(pitch);
      var chestZ = pz + 0.39 * Math.sin(pitch) + 0.24;
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [pitch, 0, 0],
        headPitch: -pitch * 0.6,
        footL: [0.21, 0.08, 0.02],
        footR: [-0.21, 0.08, 0.02],
        footRotL: [0, deg(18), 0],
        footRotR: [0, deg(-18), 0],
        kneePoleL: [0.36, py, 0.55],
        kneePoleR: [-0.36, py, 0.55],
        // Both palms cup underneath the top plate of the vertical dumbbell
        handL: [0.068, chestY, chestZ],
        handR: [-0.068, chestY, chestZ],
        handTwistL: deg(-75),
        handTwistR: deg(75),
        elbowPoleL: [0.20, chestY - 0.28, chestZ - 0.06],
        elbowPoleR: [-0.20, chestY - 0.28, chestZ - 0.06],
        dbSingleOffset: [0, -0.068, 0.01],
        dbRotSingle: [0, 0, Math.PI / 2]
      };
    }
  };

  // 4. Фронтальный присед
  EX.front_squat = {
    equipment: "barbell",
    durationSec: 3.8,
    primaryMuscles: ["quads"],
    secondaryMuscles: ["glutes", "abs", "upper_back"],
    camera: { yaw: 52, pitch: 14, dist: 3.15, target: [0, 0.92, 0] },
    phases: phasesEccCon(
      "Опускание вниз", "Локти высоко вперёд, корпус вертикальный",
      "Нижняя точка", "Не роняй локти, вес на всей стопе",
      "Подъём вверх", "Выдох, веди грудь и локти вверх"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var py = lerp(0.93, 0.50, w);
      var pz = lerp(0.0, -0.14, w);
      var pitch = deg(lerp(2, 14, w));
      // Front deltoid / clavicle rack shelf: clear of neck & deltoids; hands slightly outside shoulders
      var barY = py + 0.565 * Math.cos(pitch) - 0.125 * Math.sin(pitch);
      var barZ = pz + 0.565 * Math.sin(pitch) + 0.125 * Math.cos(pitch);
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [pitch, 0, 0],
        headPitch: -pitch * 0.6,
        footL: [0.17, 0.08, 0.02],
        footR: [-0.17, 0.08, 0.02],
        footRotL: [0, deg(12), 0],
        footRotR: [0, deg(-12), 0],
        kneePoleL: [0.26, py, 0.55],
        kneePoleR: [-0.26, py, 0.55],
        // Olympic front rack: hands slightly outside shoulders, elbows pointing forward cleanly below forearms
        handL: [0.31, barY, barZ],
        handR: [-0.31, barY, barZ],
        elbowPoleL: [0.24, barY - 0.10, barZ + 0.58],
        elbowPoleR: [-0.24, barY - 0.10, barZ + 0.58],
        handAlignBar: "overhand",
        barbellPos: [0, barY, barZ]
      };
    }
  };

  // 5. Болгарский присед
  EX.bulgarian_split_squat = {
    equipment: "dumbbells_rear_bench",
    durationSec: 3.8,
    primaryMuscles: ["quads", "glutes"],
    secondaryMuscles: ["hamstrings", "calves"],
    camera: { yaw: 64, pitch: 14, dist: 3.3, target: [0, 0.84, -0.10] },
    phases: phasesEccCon(
      "Опускание на опорной ноге", "Вес на передней стопе, лёгкий наклон корпуса",
      "Параллель бедра", "Колено передней ноги не заваливается внутрь",
      "Подъём вверх", "Выдох, вставай за счёт передней ноги"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var py = lerp(0.90, 0.53, w);
      var pz = lerp(0.08, 0.02, w);
      var pitch = deg(lerp(8, 20, w));
      var hy = py - 0.06;
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [pitch, 0, 0],
        headPitch: -pitch * 0.5,
        footL: [0.15, 0.08, 0.40],
        // Rear instep rests cleanly ON TOP of front edge of rear bench (edge z = -0.56, top y = 0.455) so shin clears edge
        footR: [-0.14, 0.50, -0.59],
        footRotL: [0, 0.05, 0],
        footRotR: [deg(168), 0, 0],
        kneePoleL: [0.18, py, 0.90],
        kneePoleR: [-0.14, py - 0.40, -0.14],
        handL: [0.28, hy, pz + 0.08],
        handR: [-0.28, hy, pz + 0.08],
        dbRotL: [0, Math.PI / 2, 0],
        dbRotR: [0, Math.PI / 2, 0]
      };
    }
  };

  // 6. Выпады с гантелями
  EX.dumbbell_lunges = {
    equipment: "dumbbells",
    durationSec: 4.0,
    primaryMuscles: ["quads", "glutes"],
    secondaryMuscles: ["hamstrings", "calves"],
    camera: { yaw: 64, pitch: 14, dist: 3.25, target: [0, 0.88, 0.10] },
    phases: phasesEccCon(
      "Шаг и опускание", "Оба колена сгибаются до 90°, корпус ровно",
      "Нижняя точка выпада", "Заднее колено почти у пола, спина прямая",
      "Возврат в стойку", "Выдох, мощно оттолкнись передней стопой"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var py = lerp(0.93, 0.56, w);
      var pz = lerp(0.0, 0.14, w);
      var pitch = deg(lerp(2, 10, w));
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [pitch, 0, 0],
        headPitch: -pitch * 0.5,
        footL: [0.14, 0.08, lerp(0.0, 0.46, w)],
        // Rear ankle rises as heel lifts so toes stay cleanly on top of floor (y = 0)
        footR: [-0.14, lerp(0.08, 0.18, w), lerp(0.0, -0.34, w)],
        footRotL: [0, 0, 0],
        footRotR: [deg(lerp(0, 46, w)), 0, 0],
        kneePoleL: [0.16, py, 0.90],
        kneePoleR: [-0.14, py - 0.36, 0.10],
        handL: [0.27, py - 0.03, pz + 0.04],
        handR: [-0.27, py - 0.03, pz + 0.04],
        dbRotL: [0, Math.PI / 2, 0],
        dbRotR: [0, Math.PI / 2, 0]
      };
    }
  };

  // 7. Румынская тяга со штангой
  EX.barbell_rdl = {
    equipment: "barbell",
    durationSec: 3.8,
    primaryMuscles: ["hamstrings", "glutes"],
    secondaryMuscles: ["lower_back", "forearms"],
    camera: { yaw: 68, pitch: 12, dist: 3.15, target: [0, 0.88, 0.05] },
    phases: phasesEccCon(
      "Отведение таза назад", "Вдох, колени мягкие, гриф скользит вдоль ног",
      "Растяжение задней поверхности", "Спина идеально прямая, гриф ниже колен",
      "Разгибание таза", "Выдох, подай таз вперёд и сожми ягодицы"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var pitch = deg(lerp(4, 78, w));
      // Soft knees (~15deg), deep hip hinge back, bar hangs straight down from shoulders along shins
      var py = lerp(0.94, 0.85, w);
      var pz = lerp(0.0, -0.34, w);
      var shY = py + 0.52 * Math.cos(pitch);
      var shZ = pz + 0.52 * Math.sin(pitch);
      var barY = shY - 0.54;
      var barZ = Math.max(0.14, shZ + 0.03);
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [pitch, 0, 0],
        headPitch: -pitch * 0.22,
        footL: [0.14, 0.08, 0.0],
        footR: [-0.14, 0.08, 0.0],
        kneePoleL: [0.15, 0.50, 0.18],
        kneePoleR: [-0.15, 0.50, 0.18],
        handL: [0.28, barY, barZ],
        handR: [-0.28, barY, barZ],
        handAlignBar: "overhand",
        elbowPoleL: [0.30, barY + 0.26, barZ - 0.10],
        elbowPoleR: [-0.30, barY + 0.26, barZ - 0.10]
      };
    }
  };

  // 8. Румынская тяга с гантелями
  EX.dumbbell_rdl = {
    equipment: "dumbbells",
    durationSec: 3.8,
    primaryMuscles: ["hamstrings", "glutes"],
    secondaryMuscles: ["lower_back", "forearms"],
    camera: { yaw: 62, pitch: 12, dist: 3.1, target: [0, 0.88, 0.05] },
    phases: phasesEccCon(
      "Отведение таза назад", "Гантели скользят вдоль бёдер, спина прямая",
      "Нижняя точка", "Чувствуй растяжение бицепса бедра",
      "Подъём вверх", "Выдох, разгибай таз и напрягай ягодицы"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var pitch = deg(lerp(4, 78, w));
      var py = lerp(0.94, 0.85, w);
      var pz = lerp(0.0, -0.34, w);
      var shY = py + 0.52 * Math.cos(pitch);
      var shZ = pz + 0.52 * Math.sin(pitch);
      var hy = shY - 0.54;
      var hz = Math.max(0.14, shZ + 0.03);
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [pitch, 0, 0],
        headPitch: -pitch * 0.22,
        footL: [0.14, 0.08, 0.0],
        footR: [-0.14, 0.08, 0.0],
        kneePoleL: [0.15, 0.50, 0.18],
        kneePoleR: [-0.15, 0.50, 0.18],
        handL: [0.21, hy, hz],
        handR: [-0.21, hy, hz],
        dbRotL: [0, 0, 0],
        dbRotR: [0, 0, 0]
      };
    }
  };

  // 9. Становая тяга
  EX.deadlift = {
    equipment: "barbell",
    durationSec: 4.0,
    primaryMuscles: ["hamstrings", "glutes", "lower_back"],
    secondaryMuscles: ["quads", "traps", "lats", "forearms"],
    camera: { yaw: 58, pitch: 14, dist: 3.25, target: [0, 0.86, 0.05] },
    phases: phasesConEcc(
      "Съём штанги с пола", "Толкай пол ногами, гриф вплотную к голеням",
      "Верхняя точка", "Выпрямись полностью, не переразгибай поясницу",
      "Подконтрольный спуск", "Отведи таз назад, затем сгибай колени"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = floor start, 1 = standing lockout
      var pitch = deg(lerp(61, 2, w));
      var py = lerp(0.52, 0.94, w);
      var pz = lerp(-0.28, -0.02, w);
      var shY = py + 0.52 * Math.cos(pitch);
      var shZ = pz + 0.52 * Math.sin(pitch);
      // Bar tracks strictly within arm reach and cleanly in front of shins & knees
      var barY = shY - 0.54;
      var barZ = Math.max(lerp(0.24, 0.16, w), shZ + 0.05);
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [pitch, 0, 0],
        headPitch: -pitch * 0.30,
        footL: [0.15, 0.08, 0.02],
        footR: [-0.15, 0.08, 0.02],
        kneePoleL: [0.17, 0.48, 0.30],
        kneePoleR: [-0.17, 0.48, 0.30],
        handL: [0.28, barY, barZ],
        handR: [-0.28, barY, barZ],
        handAlignBar: "overhand",
        elbowPoleL: [0.30, barY + 0.26, barZ - 0.14],
        elbowPoleR: [-0.30, barY + 0.26, barZ - 0.14]
      };
    }
  };

  // 10. Сгибание ног лёжа в тренажёре
  EX.lying_leg_curl = {
    equipment: "leg_curl_machine",
    durationSec: 3.4,
    primaryMuscles: ["hamstrings"],
    secondaryMuscles: ["calves", "glutes"],
    camera: { yaw: 68, pitch: 16, dist: 3.05, target: [0, 0.68, -0.05] },
    phases: phasesConEcc(
      "Сгибание ног", "Выдох, веди валик к ягодицам без рывка",
      "Пиковое сокращение", "Таз плотно прижат к скамье",
      "Медленное разгибание", "Вдох, не бросай вес вниз"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = straight, 1 = full hamstring curl toward glutes
      var kneeY = 0.665, kneeZ = -0.37;
      var ang = deg(lerp(6, 122, w)); // shin sweeps upward from -Z
      var fy = kneeY + 0.42 * Math.sin(ang);
      var fz = kneeZ - 0.42 * Math.cos(ang);
      return {
        // Torso & thighs rest solidly ON TOP of pad (pad top y = 0.5975) — zero levitation!
        pelvisPos: [0, 0.682, 0.06],
        pelvisRot: [deg(90), 0, 0],
        headPitch: deg(-18),
        footL: [0.12, fy, fz],
        footR: [-0.12, fy, fz],
        // Dorsiflexed feet (~90deg to shin) rotating cleanly with shin
        footRotL: [deg(72) + ang, 0, 0],
        footRotR: [deg(72) + ang, 0, 0],
        kneePoleL: [0.12, 0.34, -0.37],
        kneePoleR: [-0.12, 0.34, -0.37],
        handL: [0.26, 0.49, 0.64],
        handR: [-0.26, 0.49, 0.64],
        elbowPoleL: [0.34, 0.62, 0.42],
        elbowPoleR: [-0.34, 0.62, 0.42],
        rollerOffset: [0, 0.065 * Math.cos(ang), 0.065 * Math.sin(ang)]
      };
    }
  };

  // 11. Разгибание ног в тренажёре
  EX.leg_extension = {
    equipment: "leg_ext_machine",
    durationSec: 3.4,
    primaryMuscles: ["quads"],
    secondaryMuscles: ["abs"],
    camera: { yaw: 64, pitch: 15, dist: 3.05, target: [0, 0.72, 0.14] },
    phases: phasesConEcc(
      "Разгибание ног", "Выдох, плавно выпрямляй голени вверх",
      "Пауза наверху", "Сожми квадрицепсы на секунду",
      "Медленное опускание", "Вдох, держи спину прижатой к спинке"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = bent 90deg, 1 = full horizontal lockout
      var kneeY = 0.605, kneeZ = 0.34;
      var ang = deg(lerp(-88, 2, w)); // shin angle from horizontal +Z
      var fy = kneeY + 0.42 * Math.sin(ang);
      var fz = kneeZ + 0.42 * Math.cos(ang);
      return {
        pelvisPos: [0, 0.625, -0.05],
        pelvisRot: [deg(-12), 0, 0],
        headPitch: deg(10),
        footL: [0.12, fy, fz],
        footR: [-0.12, fy, fz],
        // Foot stays ~90deg to shin: when shin is down (-88deg) foot is flat; when horizontal (+2deg) toes point up
        footRotL: [deg(lerp(-4, -86, w)), 0, 0],
        footRotR: [deg(lerp(-4, -86, w)), 0, 0],
        kneePoleL: [0.12, 1.02, 0.42],
        kneePoleR: [-0.12, 1.02, 0.42],
        handL: [0.26, 0.60, 0.06],
        handR: [-0.26, 0.60, 0.06],
        elbowPoleL: [0.36, 0.76, -0.18],
        elbowPoleR: [-0.36, 0.76, -0.18],
        rollerOffset: [0, 0.06 * Math.cos(ang), -0.06 * Math.sin(ang)]
      };
    }
  };

  // 12. Ягодичный мостик
  EX.glute_bridge = {
    equipment: "barbell",
    durationSec: 3.6,
    primaryMuscles: ["glutes"],
    secondaryMuscles: ["hamstrings", "abs"],
    camera: { yaw: 64, pitch: 16, dist: 3.05, target: [0, 0.34, 0.0] },
    phases: phasesConEcc(
      "Подъём таза", "Выдох, толкайся пятками, сжимай ягодицы",
      "Верхняя точка", "Прямая линия от плеч до колен, без прогиба поясницы",
      "Опускание вниз", "Вдох, опускай таз под контролем"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      // Shoulders and head stay safely ON the floor (shY = 0.19 keeps head y >= 0.11 at peak)
      var alpha = deg(lerp(0, 22, w));
      var shY = 0.19, shZ = -0.48;
      var py = shY + 0.52 * Math.sin(alpha);
      var pz = shZ + 0.52 * Math.cos(alpha);
      var barY = py + 0.16;
      var barZ = pz - 0.01;
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [deg(-90) - alpha, 0, 0],
        spineFlex: 0,
        headPitch: deg(lerp(6, 22, w)),
        footL: [0.16, 0.08, 0.56],
        footR: [-0.16, 0.08, 0.56],
        kneePoleL: [0.18, 0.95, 0.34],
        kneePoleR: [-0.18, 0.95, 0.34],
        handL: [0.24, barY, barZ],
        handR: [-0.24, barY, barZ],
        elbowPoleL: [0.30, 0.16, -0.26],
        elbowPoleR: [-0.30, 0.16, -0.26]
      };
    }
  };

  // ========================================================================= CALVES (13..15)

  // 13. Подъём на носки сидя в тренажёре
  EX.seated_calf_raise = {
    equipment: "calf_seated_machine",
    durationSec: 3.2,
    primaryMuscles: ["calves"],
    secondaryMuscles: [],
    camera: { yaw: 62, pitch: 14, dist: 2.85, target: [0, 0.62, 0.12] },
    phases: phasesConEcc(
      "Подъём на носки", "Выдох, подними пятки максимально высоко",
      "Пауза наверху", "Задержи на секунду в пике сокращения",
      "Растяжение икр", "Вдох, плавно опусти пятки ниже платформы"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var pitchFoot = deg(lerp(-22, 32, w));
      // Pin lowest point of forefoot/toes strictly ON TOP of block (y=0.10) & ball at rear edge (z=0.345):
      // zero levitation AND zero block penetration across entire ankle ROM!
      var yBallRel = -0.077 * Math.cos(pitchFoot) - 0.112 * Math.sin(pitchFoot);
      var yToeRel  = -0.073 * Math.cos(pitchFoot) - 0.176 * Math.sin(pitchFoot);
      var ay = 0.104 - Math.min(yBallRel, yToeRel);
      var az = 0.345 - (-0.077 * Math.sin(pitchFoot) + 0.112 * Math.cos(pitchFoot));
      return {
        pelvisPos: [0, 0.615, -0.16],
        pelvisRot: [deg(4), 0, 0],
        footL: [0.13, ay, az],
        footR: [-0.13, ay, az],
        footRotL: [pitchFoot, 0, 0],
        footRotR: [pitchFoot, 0, 0],
        kneePoleL: [0.14, 0.96, 0.42],
        kneePoleR: [-0.14, 0.96, 0.42],
        handL: [0.23, 0.77 + w * 0.10, 0.24],
        handR: [-0.23, 0.77 + w * 0.10, 0.24],
        elbowPoleL: [0.34, 0.85, -0.02],
        elbowPoleR: [-0.34, 0.85, -0.02]
      };
    }
  };

  // 14. Подъём на носки стоя
  EX.standing_calf_raise = {
    equipment: "calf_standing_machine",
    durationSec: 3.2,
    primaryMuscles: ["calves"],
    secondaryMuscles: [],
    camera: { yaw: 60, pitch: 12, dist: 3.2, target: [0, 0.98, 0] },
    phases: phasesConEcc(
      "Подъём на носки", "Выдох, колени прямые, корпус ровный",
      "Верхняя точка", "Пиковое сокращение икроножных мышц",
      "Опускание пяток", "Вдох, растяни икры в нижней точке"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var pitchFoot = deg(lerp(-22, 32, w));
      // Pin lowest point of forefoot/toes strictly ON TOP of standing block (y=0.12) & ball at rear edge (z=0.085):
      // zero levitation AND zero block penetration across entire ankle ROM!
      var yBallRel = -0.077 * Math.cos(pitchFoot) - 0.112 * Math.sin(pitchFoot);
      var yToeRel  = -0.073 * Math.cos(pitchFoot) - 0.176 * Math.sin(pitchFoot);
      var ay = 0.124 - Math.min(yBallRel, yToeRel);
      var az = 0.085 - (-0.077 * Math.sin(pitchFoot) + 0.112 * Math.cos(pitchFoot));
      var py = ay + 0.84;
      return {
        pelvisPos: [0, py, az],
        pelvisRot: [0, 0, 0],
        footL: [0.13, ay, az],
        footR: [-0.13, ay, az],
        footRotL: [pitchFoot, 0, 0],
        footRotR: [pitchFoot, 0, 0],
        kneePoleL: [0.13, ay + 0.44, az + 0.22],
        kneePoleR: [-0.13, ay + 0.44, az + 0.22],
        handL: [0.27, py + 0.47, az + 0.24],
        handR: [-0.27, py + 0.47, az + 0.24],
        elbowPoleL: [0.40, py + 0.17, az + 0.06],
        elbowPoleR: [-0.40, py + 0.17, az + 0.06]
      };
    }
  };

  // 15. Подъём на носки в жиме ногами
  EX.leg_press_calf_raise = {
    equipment: "leg_press",
    durationSec: 3.2,
    primaryMuscles: ["calves"],
    secondaryMuscles: ["quads"],
    camera: { yaw: 60, pitch: 15, dist: 3.35, target: [0, 0.80, 0.12] },
    phases: phasesConEcc(
      "Жим носками", "Выдох, работают только голеностопы",
      "Максимальное разгибание", "Колени чуть мягкие, пауза 1 сек",
      "Возврат в растяжение", "Вдох, плавно отводи носки к себе"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      // Nearly straight locked legs (~8deg soft knee); ONLY ankles flex & extend on bottom edge of sled!
      var fy = lerp(1.13, 1.17, w);
      var fz = lerp(0.36, 0.40, w);
      return {
        pelvisPos: [0, 0.565, -0.24],
        pelvisRot: [deg(-42), 0, 0],
        headPitch: deg(24),
        footL: [0.14, fy, fz],
        footR: [-0.14, fy, fz],
        footRotL: [deg(lerp(-162, -104, w)), 0, 0],
        footRotR: [deg(lerp(-162, -104, w)), 0, 0],
        kneePoleL: [0.15, 0.92, 0.02],
        kneePoleR: [-0.15, 0.92, 0.02],
        handL: [0.27, 0.56, -0.22],
        handR: [-0.27, 0.56, -0.22],
        elbowPoleL: [0.40, 0.64, -0.52],
        elbowPoleR: [-0.40, 0.64, -0.52],
        // Offset sled up-forward so balls of feet sit on the LOWER lip and heels hang freely below sled
        sledOffset: [0, 0.22 + w * 0.03, 0.03 + w * 0.03]
      };
    }
  };

  // ========================================================================= CHEST (16..23)

  // 16. Жим лёжа со штангой
  EX.bench_press = {
    equipment: "barbell_bench",
    durationSec: 3.6,
    primaryMuscles: ["chest"],
    secondaryMuscles: ["front_delts", "triceps"],
    camera: { yaw: 48, pitch: 22, dist: 3.1, target: [0, 0.68, -0.05] },
    phases: phasesEccCon(
      "Опускание штанги", "Вдох, локти ~45° к корпусу, лопатки сведены",
      "Касание середины груди", "Контроль без отбива, таз на скамье",
      "Мощный жим вверх", "Выдох, выжимай гриф по лёгкой дуге вверх"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = full arm lockout, 1 = bar touches mid-chest
      var barY = lerp(1.12, 0.69, w);
      var barZ = lerp(-0.36, -0.22, w);
      return {
        pelvisPos: [0, 0.565, 0.12],
        pelvisRot: [deg(-90), 0, 0],
        spineFlex: 0,
        headPitch: 0,
        footL: [0.24, 0.08, 0.58],
        footR: [-0.24, 0.08, 0.58],
        kneePoleL: [0.28, 0.72, 0.64],
        kneePoleR: [-0.28, 0.72, 0.64],
        handL: [0.36, barY, barZ],
        handR: [-0.36, barY, barZ],
        elbowPoleL: [0.46, 0.36, -0.04],
        elbowPoleR: [-0.46, 0.36, -0.04]
      };
    }
  };

  // 17. Жим гантелей на наклонной скамье
  EX.incline_dumbbell_press = {
    equipment: "dumbbells_bench_incline",
    durationSec: 3.6,
    primaryMuscles: ["chest", "front_delts"],
    secondaryMuscles: ["triceps"],
    camera: { yaw: 44, pitch: 18, dist: 3.05, target: [0, 0.88, -0.05] },
    phases: phasesEccCon(
      "Опускание гантелей", "Вдох, веди гантели к верху груди, локти ~45°",
      "Нижняя точка", "Глубокое растяжение верха груди, спина прижата",
      "Жим вверх", "Выдох, своди гантели плавно к центру наверху"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var hx = lerp(0.18, 0.36, w);
      var hy = lerp(1.34, 0.85, w);
      var hz = lerp(-0.34, -0.26, w);
      return {
        pelvisPos: [0, 0.49, -0.015],
        pelvisRot: [deg(-58), 0, 0],
        spineFlex: 0,
        headPitch: deg(4),
        footL: [0.22, 0.08, 0.50],
        footR: [-0.22, 0.08, 0.50],
        kneePoleL: [0.24, 0.64, 0.56],
        kneePoleR: [-0.24, 0.64, 0.56],
        handL: [hx, hy, hz],
        handR: [-hx, hy, hz],
        elbowPoleL: [0.48, 0.56, -0.18],
        elbowPoleR: [-0.48, 0.56, -0.18],
        dbRotL: [0, deg(-15), 0],
        dbRotR: [0, deg(15), 0]
      };
    }
  };

  // 18. Жим гантелей лёжа
  EX.flat_dumbbell_press = {
    equipment: "dumbbells_bench_flat",
    durationSec: 3.6,
    primaryMuscles: ["chest"],
    secondaryMuscles: ["front_delts", "triceps"],
    camera: { yaw: 46, pitch: 22, dist: 3.05, target: [0, 0.66, -0.05] },
    phases: phasesEccCon(
      "Опускание гантелей", "Вдох, контролируй локти под углом 45°",
      "Растяжение груди", "Гантели на уровне груди, лопатки сведены",
      "Жим вверх", "Выдох, выжимай вверх без удара гантелей"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var hx = lerp(0.18, 0.36, w);
      var hy = lerp(1.13, 0.68, w);
      var hz = lerp(-0.36, -0.24, w);
      return {
        pelvisPos: [0, 0.565, 0.12],
        pelvisRot: [deg(-90), 0, 0],
        spineFlex: 0,
        headPitch: 0,
        footL: [0.24, 0.08, 0.58],
        footR: [-0.24, 0.08, 0.58],
        kneePoleL: [0.28, 0.72, 0.64],
        kneePoleR: [-0.28, 0.72, 0.64],
        handL: [hx, hy, hz],
        handR: [-hx, hy, hz],
        elbowPoleL: [0.48, 0.36, -0.04],
        elbowPoleR: [-0.48, 0.36, -0.04],
        dbRotL: [0, deg(-12), 0],
        dbRotR: [0, deg(12), 0]
      };
    }
  };

  // 19. Жим в тренажёре от груди
  EX.chest_press_machine = {
    equipment: "chest_press_machine",
    durationSec: 3.4,
    primaryMuscles: ["chest"],
    secondaryMuscles: ["front_delts", "triceps"],
    camera: { yaw: 48, pitch: 14, dist: 3.0, target: [0, 0.88, 0.08] },
    phases: phasesConEcc(
      "Жим вперёд", "Выдох, прижимай лопатки к спинке",
      "Выпрямление рук", "Не блокируй локти в замок",
      "Медленный возврат", "Вдох, растяни грудные под контролем"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = back near chest, 1 = pressed forward
      var hx = lerp(0.34, 0.24, w);
      var hz = lerp(0.20, 0.56, w);
      return {
        pelvisPos: [0, 0.575, 0.05],
        pelvisRot: [deg(-8), 0, 0],
        footL: [0.18, 0.08, 0.42],
        footR: [-0.18, 0.08, 0.42],
        kneePoleL: [0.20, 0.58, 0.72],
        kneePoleR: [-0.20, 0.58, 0.72],
        handL: [hx, 1.01, hz],
        handR: [-hx, 1.01, hz],
        handTwistL: deg(90),
        handTwistR: deg(-90),
        elbowPoleL: [0.58, 0.93, 0.06],
        elbowPoleR: [-0.58, 0.93, 0.06]
      };
    }
  };

  // 20. Сведение рук в тренажёре «бабочка»
  EX.pec_deck = {
    equipment: "pec_deck_machine",
    durationSec: 3.4,
    primaryMuscles: ["chest"],
    secondaryMuscles: ["front_delts"],
    camera: { yaw: 34, pitch: 15, dist: 3.05, target: [0, 0.90, 0.08] },
    phases: phasesConEcc(
      "Сведение рук", "Выдох, своди локти и ладони перед грудью",
      "Пиковое сжатие", "Задержи грудные мышцы на секунду",
      "Плавное разведение", "Вдох, не отрывай спину от спинки"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = safe open stretch, 1 = handles nearly touching in front
      var ang = deg(lerp(68, 4, w));
      var r = 0.52;
      var hx = 0.06 + r * Math.sin(ang);
      var hz = 0.02 + r * Math.cos(ang);
      return {
        pelvisPos: [0, 0.575, 0.04],
        pelvisRot: [deg(-6), 0, 0],
        footL: [0.18, 0.08, 0.42],
        footR: [-0.18, 0.08, 0.42],
        kneePoleL: [0.20, 0.58, 0.72],
        kneePoleR: [-0.20, 0.58, 0.72],
        handL: [hx, 1.03, hz],
        handR: [-hx, 1.03, hz],
        handTwistL: deg(90),
        handTwistR: deg(-90),
        elbowPoleL: [hx + 0.18, 0.97, hz - 0.20],
        elbowPoleR: [-hx - 0.18, 0.97, hz - 0.20]
      };
    }
  };

  // 21. Отжимания на брусьях
  EX.dips = {
    equipment: "dip_bars",
    durationSec: 3.6,
    primaryMuscles: ["chest", "triceps"],
    secondaryMuscles: ["front_delts"],
    camera: { yaw: 50, pitch: 14, dist: 3.2, target: [0, 1.12, 0] },
    phases: phasesEccCon(
      "Опускание вниз", "Вдох, лёгкий наклон корпуса вперёд",
      "Параллель плеч", "Не проваливайся ниже, береги плечи",
      "Выжим вверх", "Выдох, выжми себя грудью и трицепсами"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = top, 1 = bottom
      var py = lerp(1.22, 0.92, w);
      var pitch = deg(lerp(12, 24, w));
      return {
        pelvisPos: [0, py, -0.02],
        pelvisRot: [pitch, 0, 0],
        headPitch: -pitch * 0.4,
        footL: [0.06, py - 0.64, -0.26],
        footR: [-0.06, py - 0.64, -0.28],
        footRotL: [deg(35), 0, 0],
        footRotR: [deg(35), 0, 0],
        kneePoleL: [0.10, py - 0.36, 0.12],
        kneePoleR: [-0.10, py - 0.36, 0.12],
        handL: [0.29, 1.255, 0.04],
        handR: [-0.29, 1.255, 0.04],
        handTwistL: deg(90),
        handTwistR: deg(-90),
        handPitchL: deg(12),
        handPitchR: deg(12),
        elbowPoleL: [0.38, 1.48, -0.45],
        elbowPoleR: [-0.38, 1.48, -0.45]
      };
    }
  };

  // 22. Отжимания от пола
  EX.pushups = {
    equipment: "none",
    durationSec: 3.4,
    primaryMuscles: ["chest"],
    secondaryMuscles: ["triceps", "front_delts", "abs"],
    camera: { yaw: 56, pitch: 18, dist: 2.9, target: [0, 0.35, 0.05] },
    phases: phasesEccCon(
      "Опускание к полу", "Вдох, корпус прямой линией, локти ~45°",
      "Нижняя точка", "Грудь почти касается пола, пресс напряжён",
      "Выжим вверх", "Выдох, не прогибай поясницу"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = top plank, 1 = full-depth chest just above floor
      var ang = deg(lerp(76, 84, w));
      var py = lerp(0.39, 0.26, w);
      var pz = lerp(0.02, 0.05, w);
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [ang, 0, 0],
        headPitch: deg(-18),
        // Straight legs with toes planted flush on floor (y=0) — zero floor clipping!
        footL: [0.13, 0.188, -0.76],
        footR: [-0.13, 0.188, -0.76],
        footRotL: [deg(74), 0, 0],
        footRotR: [deg(74), 0, 0],
        kneePoleL: [0.13, 0.90, -0.36],
        kneePoleR: [-0.13, 0.90, -0.36],
        // Connected open flat palms planted EXACTLY flush on floor (y = 0) across full ROM!
        handL: [0.29, 0.026, 0.50],
        handR: [-0.29, 0.026, 0.50],
        flatHandL: true,
        flatHandR: true,
        elbowPoleL: [0.54, 0.38, 0.16],
        elbowPoleR: [-0.54, 0.38, 0.16]
      };
    }
  };

  // 23. Сведение рук в кроссовере
  EX.cable_crossover = {
    equipment: "cable_crossover",
    durationSec: 3.6,
    primaryMuscles: ["chest"],
    secondaryMuscles: ["front_delts", "abs"],
    camera: { yaw: 24, pitch: 14, dist: 3.6, target: [0, 1.05, 0.0] },
    phases: phasesConEcc(
      "Сведение по дуге", "Выдох, локти чуть согнуты и зафиксированы",
      "Сжатие перед грудью", "Задержи кисти вместе на секунду",
      "Плавное разведение", "Вдох, держи корпус стабильным"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = wide open fly stretch, 1 = semi-straight arms meeting in front
      var hx = lerp(0.70, 0.06, w);
      var hy = lerp(1.34, 1.04, w);
      var hz = lerp(0.08, 0.52, w);
      return {
        pelvisPos: [0, 0.90, 0.0],
        pelvisRot: [deg(18), 0, 0],
        headPitch: deg(-10),
        footL: [0.15, 0.08, 0.24],
        footR: [-0.15, 0.08, -0.22],
        footRotL: [0, 0, 0],
        footRotR: [deg(15), 0, 0],
        kneePoleL: [0.16, 0.50, 0.65],
        kneePoleR: [-0.16, 0.50, 0.25],
        handL: [hx, hy, hz],
        handR: [-hx, hy, hz],
        handTwistL: deg(70),
        handTwistR: deg(-70),
        elbowPoleL: [hx + 0.24, hy + 0.04, hz - 0.22],
        elbowPoleR: [-hx - 0.24, hy + 0.04, hz - 0.22]
      };
    }
  };

  // ========================================================================= BACK (24..32)

  // 24. Подтягивания (с весом)
  EX.pullups = {
    equipment: "pullup_bar",
    durationSec: 3.8,
    primaryMuscles: ["lats", "upper_back"],
    secondaryMuscles: ["biceps", "forearms", "abs"],
    camera: { yaw: 34, pitch: 12, dist: 3.55, target: [0, 1.42, 0] },
    phases: phasesConEcc(
      "Подтягивание вверх", "Выдох, тяни грудь к перекладине, сводя лопатки",
      "Верхняя точка", "Подбородок выше перекладины, плечи вниз",
      "Опускание в вис", "Вдох, распрями руки под контролем"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = full straight-arm dead hang, 1 = chin/chest over bar
      var py = lerp(1.19, 1.62, w);
      var pz = lerp(0.0, -0.08, w);
      return {
        pelvisPos: [0, py, pz],
        pelvisRot: [deg(lerp(-2, -12, w)), 0, 0],
        shoulderShrug: lerp(0.03, -0.02, w),
        footL: [0.06, py - 0.68, pz - 0.20],
        footR: [-0.06, py - 0.68, pz - 0.22],
        footRotL: [deg(38), 0, 0],
        footRotR: [deg(38), 0, 0],
        kneePoleL: [0.10, py - 0.38, pz + 0.15],
        kneePoleR: [-0.10, py - 0.38, pz + 0.15],
        handL: [0.36, 2.28, 0.0],
        handR: [-0.36, 2.28, 0.0],
        handAlignBar: "overhand",
        elbowPoleL: [0.50, py + 0.24, -0.10],
        elbowPoleR: [-0.50, py + 0.24, -0.10]
      };
    }
  };

  // 25. Тяга верхнего блока к груди
  EX.lat_pulldown = {
    equipment: "cable_lat",
    durationSec: 3.6,
    primaryMuscles: ["lats", "upper_back"],
    secondaryMuscles: ["biceps", "rear_delts", "forearms"],
    camera: { yaw: 40, pitch: 14, dist: 3.35, target: [0, 1.14, 0.08] },
    phases: phasesConEcc(
      "Тяга к верху груди", "Выдох, веди локти вниз и своди лопатки",
      "Нижняя точка", "Рукоять у ключиц, без отклонения назад",
      "Возврат вверх", "Вдох, плавно растяни широчайшие"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = full straight-arm stretch overhead, 1 = pulled to clavicles
      var hy = lerp(1.66, 1.12, w);
      var hz = lerp(0.04, 0.12, w);
      return {
        pelvisPos: [0, 0.605, -0.05],
        pelvisRot: [deg(lerp(-4, -12, w)), 0, 0],
        shoulderShrug: lerp(0.025, -0.02, w),
        footL: [0.16, 0.08, 0.36],
        footR: [-0.16, 0.08, 0.36],
        kneePoleL: [0.18, 0.64, 0.65],
        kneePoleR: [-0.18, 0.64, 0.65],
        handL: [0.42, hy, hz],
        handR: [-0.42, hy, hz],
        handAlignBar: "overhand",
        elbowPoleL: [0.56, hy - 0.26, -0.12],
        elbowPoleR: [-0.56, hy - 0.26, -0.12]
      };
    }
  };

  // 26. Тяга нижнего блока сидя
  EX.seated_cable_row = {
    equipment: "cable_low_row",
    durationSec: 3.6,
    primaryMuscles: ["upper_back", "lats"],
    secondaryMuscles: ["biceps", "rear_delts", "lower_back"],
    camera: { yaw: 56, pitch: 16, dist: 3.25, target: [0, 0.78, 0.16] },
    phases: phasesConEcc(
      "Тяга к животу", "Выдох, веди локти назад вдоль корпуса",
      "Сведение лопаток", "Грудь расправлена, пауза на секунду",
      "Возврат вперёд", "Вдох, держи поясницу ровной"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = reached forward, 1 = pulled to belly
      var hz = lerp(0.42, 0.02, w);
      var hy = lerp(0.86, 0.80, w);
      return {
        pelvisPos: [0, 0.60, -0.18],
        pelvisRot: [deg(lerp(12, -4, w)), 0, 0],
        // Soles parallel to +18deg footplates (z = 0.68), resting flush from heel to toe — zero clipping, zero gap!
        footL: [0.15, 0.38, 0.568],
        footR: [-0.15, 0.38, 0.568],
        footRotL: [deg(-72), 0, 0],
        footRotR: [deg(-72), 0, 0],
        kneePoleL: [0.16, 0.78, 0.22],
        kneePoleR: [-0.16, 0.78, 0.22],
        handL: [0.10, hy, hz],
        handR: [-0.10, hy, hz],
        elbowPoleL: [0.30, 0.76, -0.52],
        elbowPoleR: [-0.30, 0.76, -0.52]
      };
    }
  };

  // 27. Тяга штанги в наклоне
  EX.barbell_row = {
    equipment: "barbell",
    durationSec: 3.6,
    primaryMuscles: ["lats", "upper_back"],
    secondaryMuscles: ["lower_back", "rear_delts", "biceps"],
    camera: { yaw: 62, pitch: 14, dist: 3.15, target: [0, 0.84, 0.08] },
    phases: phasesConEcc(
      "Тяга грифа к животу", "Выдох, веди локти назад, корпус неподвижен",
      "Сведение лопаток", "Гриф у низа живота, спина прямая",
      "Опускание вниз", "Вдох, выпрямляй руки под контролем"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var barY = lerp(0.62, 0.88, w);
      var barZ = lerp(0.26, 0.12, w);
      return {
        pelvisPos: [0, 0.82, -0.16],
        pelvisRot: [deg(56), 0, 0],
        headPitch: deg(-20),
        footL: [0.16, 0.08, 0.0],
        footR: [-0.16, 0.08, 0.0],
        kneePoleL: [0.18, 0.48, 0.50],
        kneePoleR: [-0.18, 0.48, 0.50],
        handL: [0.30, barY, barZ],
        handR: [-0.30, barY, barZ],
        elbowPoleL: [0.36, 1.32, -0.18],
        elbowPoleR: [-0.36, 1.32, -0.18]
      };
    }
  };

  // 28. Тяга гантели одной рукой
  EX.one_arm_dumbbell_row = {
    equipment: "dumbbell_row_bench",
    durationSec: 3.6,
    primaryMuscles: ["lats", "upper_back"],
    secondaryMuscles: ["rear_delts", "biceps"],
    camera: { yaw: -62, pitch: 18, dist: 3.05, target: [0, 0.72, 0.05] },
    phases: phasesConEcc(
      "Тяга гантели к поясу", "Выдох, веди локоть назад-вверх вдоль тела",
      "Верхняя точка", "Корпус ровный, не разворачивай плечо",
      "Опускание вниз", "Вдох, плавно растяни широчайшую"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var hy = lerp(0.46, 0.82, w);
      var hz = lerp(0.26, 0.08, w);
      return {
        pelvisPos: [-0.03, 0.89, -0.14],
        pelvisRot: [deg(76), 0, 0],
        headPitch: deg(-26),
        footL: [0.05, 0.51, -0.48], // left knee & shin cleanly on top of bench pad, instep flat along pad
        footR: [-0.32, 0.08, -0.18], // right foot planted solidly on floor
        footRotL: [deg(168), 0, 0],
        footRotR: [0, deg(-12), 0],
        kneePoleL: [0.05, 0.50, -0.10],
        kneePoleR: [-0.32, 0.50, 0.30],
        handL: [0.05, 0.481, 0.38], // left connected open palm planted EXACTLY flush ON TOP of bench pad (y = 0.455)
        flatHandL: true,
        handR: [-0.28, hy, hz],    // right hand rowing dumbbell with neutral grip
        handTwistR: deg(90),
        elbowPoleL: [0.20, 0.76, 0.36],
        elbowPoleR: [-0.38, 1.24, -0.14],
        dbRotR: [0, Math.PI / 2, 0]
      };
    }
  };

  // 29. Тяга в рычажном тренажёре
  EX.lever_row = {
    equipment: "lever_row_machine",
    durationSec: 3.4,
    primaryMuscles: ["upper_back", "lats"],
    secondaryMuscles: ["rear_delts", "biceps"],
    camera: { yaw: 56, pitch: 15, dist: 3.05, target: [0, 0.84, 0.10] },
    phases: phasesConEcc(
      "Тяга рукоятей", "Выдох, грудь прижата к подушке, локти назад",
      "Сведение лопаток", "Задержи в точке максимального сокращения",
      "Медленный возврат", "Вдох, выпрямляй руки под контролем"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var hz = lerp(0.54, 0.14, w);
      return {
        pelvisPos: [0, 0.61, -0.06],
        pelvisRot: [deg(16), 0, 0],
        headPitch: deg(-10),
        // Feet planted solidly on the machine's angled side footplates
        footL: [0.24, 0.145, 0.34],
        footR: [-0.24, 0.145, 0.34],
        footRotL: [deg(-18), 0, 0],
        footRotR: [deg(-18), 0, 0],
        kneePoleL: [0.24, 0.64, 0.62],
        kneePoleR: [-0.24, 0.64, 0.62],
        handL: [0.25, 1.04, hz],
        handR: [-0.25, 1.04, hz],
        handTwistL: deg(90),
        handTwistR: deg(-90),
        elbowPoleL: [0.42, 1.00, -0.40],
        elbowPoleR: [-0.42, 1.00, -0.40]
      };
    }
  };

  // 30. Гиперэкстензия
  EX.hyperextension = {
    equipment: "hyperext_bench",
    durationSec: 3.8,
    primaryMuscles: ["lower_back", "glutes"],
    secondaryMuscles: ["hamstrings"],
    camera: { yaw: 64, pitch: 14, dist: 3.1, target: [0, 0.84, 0.08] },
    phases: phasesEccCon(
      "Опускание корпуса", "Вдох, сгибайся в тазобедренном суставе",
      "Нижняя точка", "Спина ровная, без округления поясницы",
      "Разгибание вверх", "Выдох, поднимись до прямой линии тела"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = straight aligned with legs (~42deg), 1 = hinged down (~118deg)
      var pitch = deg(lerp(42, 118, w));
      var shY = 0.85 + 0.52 * Math.cos(pitch);
      var shZ = 0.14 + 0.52 * Math.sin(pitch);
      // Occiput (back of head) along spine up + backward normal so hands rest directly behind the head
      var headY = 0.85 + 0.69 * Math.cos(pitch) + 0.105 * Math.sin(pitch);
      var headZ = 0.14 + 0.69 * Math.sin(pitch) - 0.105 * Math.cos(pitch);
      return {
        pelvisPos: [0, 0.85, 0.14],
        pelvisRot: [pitch, 0, 0],
        headPitch: deg(-10),
        footL: [0.12, 0.23, -0.45],
        footR: [-0.12, 0.23, -0.45],
        footRotL: [deg(46), 0, 0],
        footRotR: [deg(46), 0, 0],
        kneePoleL: [0.12, 0.42, 0.08],
        kneePoleR: [-0.12, 0.42, 0.08],
        // Both hands held cleanly behind the head (на затылке) with elbows wide
        handL: [0.068, headY, headZ],
        handR: [-0.068, headY, headZ],
        elbowPoleL: [0.48, shY + 0.16 * Math.sin(pitch), shZ - 0.16 * Math.cos(pitch)],
        elbowPoleR: [-0.48, shY + 0.16 * Math.sin(pitch), shZ - 0.16 * Math.cos(pitch)]
      };
    }
  };

  // 31. Шраги с гантелями
  EX.dumbbell_shrugs = {
    equipment: "dumbbells",
    durationSec: 3.0,
    primaryMuscles: ["traps"],
    secondaryMuscles: ["forearms"],
    camera: { yaw: 26, pitch: 12, dist: 2.95, target: [0, 1.12, 0] },
    phases: phasesConEcc(
      "Подъём плеч к ушам", "Выдох, руки прямые, движение строго вверх",
      "Пауза наверху", "Сожми трапеции без вращения плечами",
      "Опускание плеч", "Вдох, полностью расслабь плечи вниз"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var shrug = lerp(-0.015, 0.055, w);
      return {
        pelvisPos: [0, 0.93, 0],
        pelvisRot: [0, 0, 0],
        shoulderShrug: shrug,
        footL: [0.14, 0.08, 0],
        footR: [-0.14, 0.08, 0],
        handL: [0.27, 0.89 + shrug, 0.02],
        handR: [-0.27, 0.89 + shrug, 0.02],
        dbRotL: [0, Math.PI / 2, 0],
        dbRotR: [0, Math.PI / 2, 0]
      };
    }
  };

  // 32. Вис на турнике
  EX.dead_hang = {
    equipment: "pullup_bar",
    durationSec: 4.2,
    primaryMuscles: ["forearms", "lats"],
    secondaryMuscles: ["upper_back", "abs"],
    camera: { yaw: 32, pitch: 10, dist: 3.55, target: [0, 1.32, 0] },
    phases: [
      { t: 0.00, title: "Активный вис", cue: "Сведи лопатки и опусти плечи от ушей", activation: 0.85 },
      { t: 0.50, title: "Ровное дыхание", cue: "Пресс собран, корпус не раскачивается", activation: 0.65 }
    ],
    poseAt: function (t) {
      var w = 0.5 - 0.5 * Math.cos(t * Math.PI * 2);
      // Full straight-arm dead hang with subtle scapular depression
      var py = lerp(1.18, 1.23, w);
      return {
        pelvisPos: [0, py, 0],
        pelvisRot: [0, 0, 0],
        shoulderShrug: lerp(0.035, -0.02, w),
        footL: [0.10, py - 0.83, -0.02],
        footR: [-0.10, py - 0.83, -0.02],
        footRotL: [deg(22), 0, 0],
        footRotR: [deg(22), 0, 0],
        kneePoleL: [0.10, py - 0.42, 0.25],
        kneePoleR: [-0.10, py - 0.42, 0.25],
        handL: [0.34, 2.28, 0],
        handR: [-0.34, 2.28, 0],
        elbowPoleL: [0.34, 1.92, -0.12],
        elbowPoleR: [-0.34, 1.92, -0.12]
      };
    }
  };

  // ========================================================================= SHOULDERS (33..37)

  // 33. Жим гантелей сидя
  EX.seated_dumbbell_press = {
    equipment: "dumbbells_bench_seated",
    durationSec: 3.6,
    primaryMuscles: ["front_delts", "side_delts"],
    secondaryMuscles: ["triceps", "traps"],
    camera: { yaw: 34, pitch: 14, dist: 3.15, target: [0, 1.05, 0] },
    phases: phasesConEcc(
      "Жим вверх", "Выдох, спина прижата к спинке, без прогиба",
      "Верхняя точка", "Руки почти прямые, гантели над плечами",
      "Опускание к плечам", "Вдох, опусти до уровня ушей под контролем"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var hx = lerp(0.32, 0.18, w);
      var hy = lerp(1.20, 1.64, w);
      var hz = lerp(0.14, 0.04, w);
      return {
        pelvisPos: [0, 0.575, 0.08],
        pelvisRot: [deg(-12), 0, 0],
        footL: [0.20, 0.08, 0.44],
        footR: [-0.20, 0.08, 0.44],
        kneePoleL: [0.22, 0.62, 0.74],
        kneePoleR: [-0.22, 0.62, 0.74],
        handL: [hx, hy, hz],
        handR: [-hx, hy, hz],
        elbowPoleL: [0.54, hy - 0.26, 0.12],
        elbowPoleR: [-0.54, hy - 0.26, 0.12],
        dbRotL: [0, 0, 0],
        dbRotR: [0, 0, 0]
      };
    }
  };

  // 34. Жим штанги стоя
  EX.overhead_barbell_press = {
    equipment: "barbell",
    durationSec: 3.6,
    primaryMuscles: ["front_delts", "side_delts"],
    secondaryMuscles: ["triceps", "traps", "abs"],
    camera: { yaw: 44, pitch: 12, dist: 3.65, target: [0, 1.24, 0] },
    phases: phasesConEcc(
      "Жим над головой", "Выдох, напряги пресс и ягодицы, жми вверх",
      "Фиксация наверху", "Гриф точно над макушкой, без прогиба поясницы",
      "Опускание к ключицам", "Вдох, локти слегка впереди грифа"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var barY = lerp(1.46, 1.98, w);
      var barZ = lerp(0.18, 0.02, w);
      return {
        pelvisPos: [0, 0.93, 0],
        pelvisRot: [0, 0, 0],
        headPitch: deg(lerp(0, -10, Math.sin(w * Math.PI))),
        footL: [0.16, 0.08, 0],
        footR: [-0.16, 0.08, 0],
        handL: [0.32, barY, barZ],
        handR: [-0.32, barY, barZ],
        handAlignBar: "overhand",
        elbowPoleL: [0.30, barY - 0.26, 0.34],
        elbowPoleR: [-0.30, barY - 0.26, 0.34]
      };
    }
  };

  // 35. Подъём гантелей в стороны
  EX.lateral_raises = {
    equipment: "dumbbells",
    durationSec: 3.4,
    primaryMuscles: ["side_delts"],
    secondaryMuscles: ["traps", "front_delts"],
    camera: { yaw: 20, pitch: 12, dist: 3.1, target: [0, 1.06, 0] },
    phases: phasesConEcc(
      "Подъём в стороны", "Выдох, веди локти в стороны, плечи опущены",
      "Уровень плеч", "Не поднимай выше плеч, короткая пауза",
      "Медленное опускание", "Вдох, не бросай гантели вниз"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var ang = deg(lerp(8, 86, w));
      var r = 0.53;
      var hx = 0.21 + r * Math.sin(ang);
      var hy = 1.40 - r * Math.cos(ang);
      var hz = lerp(0.06, 0.14, w);
      return {
        pelvisPos: [0, 0.93, 0],
        pelvisRot: [deg(4), 0, 0],
        footL: [0.15, 0.08, 0],
        footR: [-0.15, 0.08, 0],
        handL: [hx, hy, hz],
        handR: [-hx, hy, hz],
        elbowPoleL: [hx, hy + 0.18, hz - 0.28],
        elbowPoleR: [-hx, hy + 0.18, hz - 0.28],
        dbRotL: [0, Math.PI / 2, 0],
        dbRotR: [0, Math.PI / 2, 0]
      };
    }
  };

  // 36. Подъём гантелей в наклоне
  EX.bent_over_lateral_raises = {
    equipment: "dumbbells",
    durationSec: 3.4,
    primaryMuscles: ["rear_delts"],
    secondaryMuscles: ["upper_back", "side_delts"],
    camera: { yaw: 44, pitch: 18, dist: 3.1, target: [0, 0.88, 0.12] },
    phases: phasesConEcc(
      "Разведение в наклоне", "Выдох, веди локти в стороны до линии спины",
      "Пик сокращения", "Задние дельты напряжены, корпус не встаёт",
      "Медленный спуск", "Вдох, сохраняй наклон корпуса"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var ang = deg(lerp(10, 84, w));
      var r = 0.52;
      var hx = 0.18 + r * Math.sin(ang);
      var hy = 1.04 - r * Math.cos(ang);
      var hz = lerp(0.34, 0.26, w);
      return {
        pelvisPos: [0, 0.84, -0.18],
        pelvisRot: [deg(70), 0, 0],
        headPitch: deg(-24),
        footL: [0.16, 0.08, 0],
        footR: [-0.16, 0.08, 0],
        kneePoleL: [0.18, 0.48, 0.50],
        kneePoleR: [-0.18, 0.48, 0.50],
        handL: [hx, hy, hz],
        handR: [-hx, hy, hz],
        elbowPoleL: [hx, hy + 0.24, hz - 0.20],
        elbowPoleR: [-hx, hy + 0.24, hz - 0.20],
        dbRotL: [0, Math.PI / 2, 0],
        dbRotR: [0, Math.PI / 2, 0]
      };
    }
  };

  // 37. Тяга к подбородку на блоке
  EX.cable_upright_row = {
    equipment: "cable_low_single",
    durationSec: 3.4,
    primaryMuscles: ["side_delts", "traps"],
    secondaryMuscles: ["front_delts", "biceps"],
    camera: { yaw: 38, pitch: 12, dist: 3.15, target: [0, 1.02, 0.16] },
    phases: phasesConEcc(
      "Тяга вдоль тела", "Выдох, веди локти вверх и в стороны",
      "Уровень верха груди", "Локти выше кистей, плечи не задирай",
      "Опускание вниз", "Вдох, опусти рукоять под контролем"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var hy = lerp(0.90, 1.32, w);
      var hz = lerp(0.20, 0.20, w);
      return {
        pelvisPos: [0, 0.93, 0],
        pelvisRot: [0, 0, 0],
        footL: [0.16, 0.08, 0],
        footR: [-0.16, 0.08, 0],
        handL: [0.15, hy, hz],
        handR: [-0.15, hy, hz],
        elbowPoleL: [0.58, hy + 0.30, 0.05],
        elbowPoleR: [-0.58, hy + 0.30, 0.05]
      };
    }
  };

  // ========================================================================= ARMS (38..43)

  // 38. Сгибания рук с гантелями
  EX.dumbbell_curls = {
    equipment: "dumbbells",
    durationSec: 3.4,
    primaryMuscles: ["biceps"],
    secondaryMuscles: ["forearms"],
    camera: { yaw: 44, pitch: 12, dist: 2.95, target: [0, 1.06, 0.04] },
    phases: phasesConEcc(
      "Сгибание рук", "Выдох, локти прижаты к бокам, без раскачки",
      "Пик сокращения", "Сожми бицепсы у плеч",
      "Медленное разгибание", "Вдох, плавно опусти гантели вниз"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var elbowY = 1.19, elbowZ = 0.05;
      var ang = deg(lerp(-70, 68, w));
      var hy = elbowY + 0.27 * Math.sin(ang);
      var hz = elbowZ + 0.27 * Math.cos(ang);
      return {
        pelvisPos: [0, 0.93, 0],
        pelvisRot: [0, 0, 0],
        footL: [0.15, 0.08, 0],
        footR: [-0.15, 0.08, 0],
        // Constant supinated grip with wide clearance beside thighs (zero dumbbell spinning or thigh clipping!)
        handL: [0.31, hy, hz],
        handR: [-0.31, hy, hz],
        handAlignBar: "underhand",
        elbowPoleL: [0.29, 1.05, -0.32],
        elbowPoleR: [-0.29, 1.05, -0.32],
        dbRotL: [0, 0, 0],
        dbRotR: [0, 0, 0]
      };
    }
  };

  // 39. Сгибания рук со штангой
  EX.barbell_curls = {
    equipment: "barbell_small",
    durationSec: 3.4,
    primaryMuscles: ["biceps"],
    secondaryMuscles: ["forearms"],
    camera: { yaw: 48, pitch: 12, dist: 3.05, target: [0, 1.06, 0.05] },
    phases: phasesConEcc(
      "Подъём штанги", "Выдох, локти зафиксированы у корпуса",
      "Верхняя точка", "Спина ровная, не помогай поясницей",
      "Опускание вниз", "Вдох, контролируй спуск до выпрямления"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var elbowY = 1.19, elbowZ = 0.06;
      var ang = deg(lerp(-66, 66, w));
      var barY = elbowY + 0.27 * Math.sin(ang);
      var barZ = elbowZ + 0.27 * Math.cos(ang);
      return {
        pelvisPos: [0, 0.93, 0],
        pelvisRot: [0, 0, 0],
        footL: [0.15, 0.08, 0],
        footR: [-0.15, 0.08, 0],
        handL: [0.26, barY, barZ],
        handR: [-0.26, barY, barZ],
        handAlignBar: "underhand",
        elbowPoleL: [0.26, 1.05, -0.32],
        elbowPoleR: [-0.26, 1.05, -0.32]
      };
    }
  };

  // 40. Молотковые сгибания
  EX.hammer_curls = {
    equipment: "dumbbells",
    durationSec: 3.4,
    primaryMuscles: ["biceps", "forearms"],
    secondaryMuscles: [],
    camera: { yaw: 44, pitch: 12, dist: 2.95, target: [0, 1.06, 0.04] },
    phases: phasesConEcc(
      "Подъём молотком", "Выдох, ладони развёрнуты друг к другу",
      "Верхняя точка", "Локти прижаты к бокам, не крути кисти",
      "Медленный спуск", "Вдох, плавно выпрями руки"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var elbowY = 1.19, elbowZ = 0.04;
      var ang = deg(lerp(-82, 52, w));
      var hy = elbowY + 0.27 * Math.sin(ang);
      var hz = elbowZ + 0.27 * Math.cos(ang);
      return {
        pelvisPos: [0, 0.93, 0],
        pelvisRot: [0, 0, 0],
        footL: [0.15, 0.08, 0],
        footR: [-0.15, 0.08, 0],
        handL: [0.27, hy, hz],
        handR: [-0.27, hy, hz],
        // True neutral hammer grip: palms face inward and dumbbells stay clear of front delts at top
        handTwistL: deg(90),
        handTwistR: deg(-90),
        elbowPoleL: [0.27, 1.05, -0.32],
        elbowPoleR: [-0.27, 1.05, -0.32],
        dbRotL: [Math.PI / 2 - ang, Math.PI / 2, 0],
        dbRotR: [Math.PI / 2 - ang, Math.PI / 2, 0]
      };
    }
  };

  // 41. Разгибания рук на верхнем блоке (канатная и прямая рукоять)
  EX.triceps_pushdown = {
    equipment: "cable_high_rope",
    variants: [
      { id: "rope", label: "Канат", equipment: "cable_high_rope" },
      { id: "bar",  label: "Прямая рукоять", equipment: "cable_high_bar" }
    ],
    durationSec: 3.2,
    primaryMuscles: ["triceps"],
    secondaryMuscles: ["forearms"],
    camera: { yaw: 58, pitch: 12, dist: 3.15, target: [0, 1.08, 0.20] },
    phases: phasesConEcc(
      "Разгибание вниз", "Выдох, локти неподвижно прижаты к бокам",
      "Полное выпрямление", "Сожми трицепсы в нижней точке",
      "Подконтрольный возврат", "Вдох, не поднимай плечи"
    ),
    poseAt: function (t, variant) {
      var w = repWave(t); // 0 = elbows bent 90+, 1 = arms extended down
      var isBar = variant === "bar";
      var elbowY = 1.15, elbowZ = 0.14;
      var ang = deg(lerp(32, -76, w));
      var hy = elbowY + 0.27 * Math.sin(ang);
      var hz = elbowZ + 0.27 * Math.cos(ang);
      var hx = isBar ? 0.17 : lerp(0.11, 0.23, w);
      var pose = {
        pelvisPos: [0, 0.92, 0.0],
        pelvisRot: [deg(10), 0, 0],
        footL: [0.15, 0.08, 0.08],
        footR: [-0.15, 0.08, -0.06],
        handL: [hx, hy, hz],
        handR: [-hx, hy, hz],
        elbowPoleL: [0.24, 1.02, -0.24],
        elbowPoleR: [-0.24, 1.02, -0.24]
      };
      if (isBar) {
        pose.handAlignBar = "overhand";
      } else {
        pose.handTwistL = deg(90);
        pose.handTwistR = deg(-90);
      }
      return pose;
    }
  };

  // 42. Французский жим
  EX.skullcrushers = {
    equipment: "barbell_bench_flat",
    durationSec: 3.4,
    primaryMuscles: ["triceps"],
    secondaryMuscles: ["forearms"],
    camera: { yaw: 62, pitch: 18, dist: 3.05, target: [0, 0.72, -0.18] },
    phases: phasesEccCon(
      "Опускание ко лбу", "Вдох, сгибай только локти, плечи неподвижны",
      "Нижняя точка", "Локти не расходятся в стороны",
      "Разгибание вверх", "Выдох, выпрями руки силой трицепсов"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = vertical arms, 1 = lowered cleanly to forehead/crown
      var elbowY = 0.86, elbowZ = -0.38;
      var ang = deg(lerp(90, 200, w));
      var barY = elbowY + 0.27 * Math.sin(ang);
      var barZ = elbowZ + 0.27 * Math.cos(ang);
      return {
        pelvisPos: [0, 0.565, 0.12],
        pelvisRot: [deg(-90), 0, 0],
        spineFlex: 0,
        headPitch: 0,
        footL: [0.22, 0.08, 0.58],
        footR: [-0.22, 0.08, 0.58],
        kneePoleL: [0.26, 0.72, 0.64],
        kneePoleR: [-0.26, 0.72, 0.64],
        handL: [0.18, barY, barZ],
        handR: [-0.18, barY, barZ],
        elbowPoleL: [0.19, 1.24, -0.26],
        elbowPoleR: [-0.19, 1.24, -0.26]
      };
    }
  };

  // 43. Жим узким хватом
  EX.close_grip_bench = {
    equipment: "barbell_bench",
    durationSec: 3.6,
    primaryMuscles: ["triceps", "chest"],
    secondaryMuscles: ["front_delts"],
    camera: { yaw: 48, pitch: 22, dist: 3.1, target: [0, 0.68, -0.05] },
    phases: phasesEccCon(
      "Опускание штанги", "Вдох, хват на ширине плеч, локти вдоль корпуса",
      "Касание низа груди", "Запястья прямые, контроль без отбива",
      "Жим вверх", "Выдох, выжимай штангу трицепсами и грудью"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var barY = lerp(1.13, 0.69, w);
      var barZ = lerp(-0.34, -0.18, w);
      return {
        pelvisPos: [0, 0.565, 0.12],
        pelvisRot: [deg(-90), 0, 0],
        spineFlex: 0,
        headPitch: 0,
        footL: [0.24, 0.08, 0.58],
        footR: [-0.24, 0.08, 0.58],
        kneePoleL: [0.28, 0.72, 0.64],
        kneePoleR: [-0.28, 0.72, 0.64],
        handL: [0.22, barY, barZ],
        handR: [-0.22, barY, barZ],
        elbowPoleL: [0.28, 0.34, 0.08],
        elbowPoleR: [-0.28, 0.34, 0.08]
      };
    }
  };

  // ========================================================================= CORE & CARRIES (44..50)

  // 44. Планка
  EX.plank = {
    equipment: "none",
    durationSec: 4.0,
    primaryMuscles: ["abs", "obliques"],
    secondaryMuscles: ["lower_back", "front_delts", "glutes"],
    camera: { yaw: 64, pitch: 16, dist: 2.85, target: [0, 0.28, 0.0] },
    phases: [
      { t: 0.00, title: "Удержание прямой линии", cue: "Напряги пресс и ягодицы, локти под плечами", activation: 0.90 },
      { t: 0.50, title: "Ровное дыхание", cue: "Не прогибай поясницу, шея на линии спины", activation: 0.75 }
    ],
    poseAt: function (t) {
      var breath = Math.sin(t * Math.PI * 2) * 0.008;
      return {
        pelvisPos: [0, 0.36 + breath, 0.02],
        pelvisRot: [deg(82), 0, 0],
        headPitch: deg(-16),
        // Toes planted flush on floor (y = 0) + kneePole far ABOVE leg axis so legs stay straight & never flip/sink!
        footL: [0.12, 0.188, -0.78],
        footR: [-0.12, 0.188, -0.78],
        footRotL: [deg(74), 0, 0],
        footRotR: [deg(74), 0, 0],
        kneePoleL: [0.12, 0.95, -0.38],
        kneePoleR: [-0.12, 0.95, -0.38],
        handL: [0.16, 0.05, 0.68],
        handR: [-0.16, 0.05, 0.68],
        elbowPoleL: [0.22, 0.04, 0.38],
        elbowPoleR: [-0.22, 0.04, 0.38]
      };
    }
  };

  // 45. Скручивания с отягощением
  EX.weighted_crunch = {
    equipment: "dumbbell_single",
    durationSec: 3.4,
    primaryMuscles: ["abs"],
    secondaryMuscles: ["obliques"],
    camera: { yaw: 64, pitch: 18, dist: 2.85, target: [0, 0.32, 0.02] },
    phases: phasesConEcc(
      "Скручивание вверх", "Выдох, отрывай лопатки от пола, поясница прижата",
      "Пик напряжения пресса", "Не тяни шею, скручивай грудной отдел",
      "Медленный спуск", "Вдох, опускайся без расслабления пресса"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      var flex = deg(lerp(6, 54, w));
      var hy = lerp(0.38, 0.62, w);
      var hz = lerp(-0.28, -0.10, w);
      return {
        pelvisPos: [0, 0.16, 0.04],
        pelvisRot: [deg(-86), 0, 0],
        spineFlex: flex,
        headPitch: deg(lerp(12, 22, w)),
        footL: [0.15, 0.08, 0.62],
        footR: [-0.15, 0.08, 0.62],
        kneePoleL: [0.16, 0.90, 0.36],
        kneePoleR: [-0.16, 0.90, 0.36],
        handL: [0.06, hy, hz],
        handR: [-0.06, hy, hz],
        elbowPoleL: [0.30, 0.26, -0.32],
        elbowPoleR: [-0.30, 0.26, -0.32],
        dbRotSingle: [0, 0, 0]
      };
    }
  };

  // 46. Подъём ног в висе
  EX.hanging_leg_raise = {
    equipment: "pullup_bar",
    durationSec: 3.8,
    primaryMuscles: ["abs"],
    secondaryMuscles: ["obliques", "forearms", "quads"],
    camera: { yaw: 62, pitch: 10, dist: 3.6, target: [0, 1.30, 0.14] },
    phases: phasesConEcc(
      "Подъём ног", "Выдох, поднимай ноги до параллели без раскачки",
      "Подкрутка таза", "Максимальное сокращение пресса",
      "Подконтрольное опускание", "Вдох, не раскачивай корпус"
    ),
    poseAt: function (t) {
      var w = repWave(t); // 0 = full straight-arm hang, 1 = legs raised horizontal + pelvic tilt
      var legAng = deg(lerp(4, 96, w)); // forward angle from straight down
      var r = 0.82;
      var fy = 1.18 - r * Math.cos(legAng);
      var fz = r * Math.sin(legAng);
      return {
        pelvisPos: [0, 1.20, 0],
        pelvisRot: [deg(lerp(0, -18, w)), 0, 0],
        spineFlex: deg(lerp(0, 18, w)),
        footL: [0.10, fy, fz],
        footR: [-0.10, fy, fz],
        footRotL: [deg(20) - legAng * 0.8, 0, 0],
        footRotR: [deg(20) - legAng * 0.8, 0, 0],
        kneePoleL: [0.10, fy + 0.35, fz + 0.25],
        kneePoleR: [-0.10, fy + 0.35, fz + 0.25],
        handL: [0.32, 2.28, 0],
        handR: [-0.32, 2.28, 0],
        handAlignBar: "overhand",
        elbowPoleL: [0.32, 1.92, -0.10],
        elbowPoleR: [-0.32, 1.92, -0.10]
      };
    }
  };

  // 47. Скручивания на блоке («молитва» с канатной рукоятью)
  EX.cable_crunch = {
    equipment: "cable_high_rope",
    durationSec: 3.4,
    primaryMuscles: ["abs"],
    secondaryMuscles: ["obliques"],
    camera: { yaw: 62, pitch: 14, dist: 3.1, target: [0, 0.72, 0.14] },
    phases: phasesConEcc(
      "Скручивание вниз", "Выдох, тяни локти к коленям за счёт пресса",
      "Нижняя точка", "Таз неподвижен, спина скручена дугой",
      "Возврат в растяжение", "Вдох, плавно распрями грудной отдел"
    ),
    poseAt: function (t) {
      var w = repWave(t);
      // Upright kneeling start -> deep rounded-spine crunch toward thighs/knees with rope handle
      var pitch = deg(lerp(6, 48, w));
      var flex = deg(lerp(4, 64, w));
      var hy = lerp(1.16, 0.58, w);
      var hz = lerp(0.14, 0.48, w);
      return {
        pelvisPos: [0, 0.54, lerp(-0.30, -0.38, w)],
        pelvisRot: [pitch, 0, 0],
        spineFlex: flex,
        headPitch: deg(lerp(6, 22, w)),
        footL: [0.15, 0.08, -0.72],
        footR: [-0.15, 0.08, -0.72],
        footRotL: [deg(84), 0, 0],
        footRotR: [deg(84), 0, 0],
        kneePoleL: [0.16, 0.04, -0.12],
        kneePoleR: [-0.16, 0.04, -0.12],
        // Hands hold rope handles clearly IN FRONT of head/forehead so ropes & hub stay 100% clear of skull!
        handL: [0.15, hy, hz],
        handR: [-0.15, hy, hz],
        handTwistL: deg(90),
        handTwistR: deg(-90),
        elbowPoleL: [0.28, hy - 0.22, hz + 0.12],
        elbowPoleR: [-0.28, hy - 0.22, hz + 0.12]
      };
    }
  };

  // 48. Прогулка фермера
  EX.farmers_walk = {
    equipment: "dumbbells",
    durationSec: 2.2,
    primaryMuscles: ["forearms", "traps", "abs"],
    secondaryMuscles: ["obliques", "quads", "calves", "glutes"],
    camera: { yaw: 42, pitch: 12, dist: 3.15, target: [0, 0.96, 0] },
    phases: [
      { t: 0.00, title: "Короткий шаг левой", cue: "Плечи расправлены, корпус вертикальный", activation: 0.85 },
      { t: 0.50, title: "Короткий шаг правой", cue: "Не раскачивайся из стороны в сторону, хват плотный", activation: 0.85 }
    ],
    poseAt: function (t) {
      var ph = t * Math.PI * 2;
      var strideL = Math.sin(ph) * 0.20;
      var liftL = Math.max(0, Math.cos(ph)) * 0.06;
      var strideR = Math.sin(ph + Math.PI) * 0.20;
      var liftR = Math.max(0, Math.cos(ph + Math.PI)) * 0.06;
      var bob = Math.abs(Math.sin(ph)) * 0.015;
      return {
        pelvisPos: [0, 0.92 + bob, 0],
        pelvisRot: [deg(2), Math.sin(ph) * 0.04, 0],
        footL: [0.14, 0.08 + liftL, strideL],
        footR: [-0.14, 0.08 + liftR, strideR],
        footRotL: [deg(liftL * 220), 0, 0],
        footRotR: [deg(liftR * 220), 0, 0],
        kneePoleL: [0.15, 0.54, strideL + 0.35],
        kneePoleR: [-0.15, 0.54, strideR + 0.35],
        handL: [0.29, 0.89 + bob, 0.02],
        handR: [-0.29, 0.89 + bob, 0.02],
        dbRotL: [0, Math.PI / 2, 0],
        dbRotR: [0, Math.PI / 2, 0]
      };
    }
  };

  // 49. Переноска груза у груди
  EX.front_rack_carry = {
    equipment: "dumbbells",
    durationSec: 2.2,
    primaryMuscles: ["abs", "upper_back"],
    secondaryMuscles: ["front_delts", "biceps", "quads", "calves"],
    camera: { yaw: 44, pitch: 12, dist: 3.15, target: [0, 0.96, 0] },
    phases: [
      { t: 0.00, title: "Ровный шаг левой", cue: "Гантели у груди, локти прижаты, пресс напряжён", activation: 0.85 },
      { t: 0.50, title: "Ровный шаг правой", cue: "Держи корпус вертикально, не отклоняйся назад", activation: 0.85 }
    ],
    poseAt: function (t) {
      var ph = t * Math.PI * 2;
      var strideL = Math.sin(ph) * 0.19;
      var liftL = Math.max(0, Math.cos(ph)) * 0.06;
      var strideR = Math.sin(ph + Math.PI) * 0.19;
      var liftR = Math.max(0, Math.cos(ph + Math.PI)) * 0.06;
      var bob = Math.abs(Math.sin(ph)) * 0.015;
      return {
        pelvisPos: [0, 0.92 + bob, 0],
        pelvisRot: [deg(2), Math.sin(ph) * 0.03, 0],
        footL: [0.14, 0.08 + liftL, strideL],
        footR: [-0.14, 0.08 + liftR, strideR],
        footRotL: [deg(liftL * 220), 0, 0],
        footRotR: [deg(liftR * 220), 0, 0],
        kneePoleL: [0.15, 0.54, strideL + 0.35],
        kneePoleR: [-0.15, 0.54, strideR + 0.35],
        handL: [0.23, 1.34 + bob, 0.24],
        handR: [-0.23, 1.34 + bob, 0.24],
        handAlignBar: "underhand",
        elbowPoleL: [0.26, 1.04 + bob, 0.28],
        elbowPoleR: [-0.26, 1.04 + bob, 0.28],
        dbRotL: [0, 0, 0],
        dbRotR: [0, 0, 0]
      };
    }
  };

  // 50. Боковая планка
  EX.side_plank = {
    equipment: "none",
    durationSec: 4.0,
    primaryMuscles: ["obliques", "abs"],
    secondaryMuscles: ["side_delts", "glutes"],
    camera: { yaw: 16, pitch: 18, dist: 2.85, target: [0, 0.34, 0] },
    phases: [
      { t: 0.00, title: "Удержание корпуса", cue: "Локоть строго под плечом, таз не проваливается", activation: 0.92 },
      { t: 0.50, title: "Прямая линия тела", cue: "Стопы вместе, косые мышцы и ягодицы напряжены", activation: 0.78 }
    ],
    poseAt: function (t) {
      var breath = Math.sin(t * Math.PI * 2) * 0.01;
      return {
        pelvisPos: [0.0, 0.39 + breath, 0],
        pelvisRot: [0, 0, deg(68)], // straight lateral plank line, head toward -X, legs straight toward +X
        headPitch: 0,
        // Straight legs stacked cleanly on top of each other (L = 0.85)
        footL: [0.81, 0.17, 0.0],
        footR: [0.78, 0.09, 0.0],
        footRotL: [0, 0, deg(82)],
        footRotR: [0, 0, deg(82)],
        kneePoleL: [0.42, 0.33, 0.08],
        kneePoleR: [0.40, 0.19, 0.08],
        // Right arm (lower side, -X): elbow directly under shoulder on floor, forearm forward along floor
        handR: [-0.56, 0.06, 0.27],
        elbowPoleR: [-0.56, 0.06, -0.15],
        // Left arm (upper side) rests on hip
        handL: [0.02, 0.56 + breath, 0.04],
        elbowPoleL: [-0.20, 0.80 + breath, -0.08]
      };
    }
  };

  window.GIGA_EXERCISES = EX;
})();
