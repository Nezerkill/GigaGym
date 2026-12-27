/* GigaGym 3D Interactive Mistake Modifiers & Per-Exercise Mistake Definitions (all 50 exercises) */
(function () {
  "use strict";

  var D = Math.PI / 180;
  function deg(a) { return a * D; }
  function clonePose(p) {
    var out = {};
    for (var k in p) {
      if (!Object.prototype.hasOwnProperty.call(p, k)) continue;
      out[k] = Array.isArray(p[k]) ? p[k].slice() : p[k];
    }
    return out;
  }
  function repW(t) {
    if (t < 0.44) {
      var u = t / 0.44;
      return u < 0.5 ? 4 * u * u * u : 1 - Math.pow(-2 * u + 2, 3) / 2;
    }
    if (t < 0.56) return 1.0;
    if (t < 0.92) {
      var v = (t - 0.56) / 0.36;
      return 1.0 - (v < 0.5 ? 4 * v * v * v : 1 - Math.pow(-2 * v + 2, 3) / 2);
    }
    return 0.0;
  }

  // Reusable biomechanical 3D mistake mutators
  var MODS = {
    // 1. Half range of motion (cuts depth / extension to 46%)
    half_rom: {
      evalPose: function (ex, t, variant) {
        // Compress timeline so rep only reaches ~46% of full amplitude
        var w = repW(t);
        var halfT = w * 0.22; // maps w in [0..1] to t in [0..0.22] (~half way to 0.44 peak)
        return ex.poseAt(halfT, variant);
      }
    },

    // 2. Elbows flared out to 90 degrees (bench press, dumbbell presses, dips, pushups, machines)
    flared_elbows: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var w = repW(t);
        var f = 0.45 + 0.55 * w;
        var pRotX = (p.pelvisRot && p.pelvisRot[0]) || 0;
        var isProne = pRotX > deg(45);   // pushups: facing down (+Z is toward head/shoulders)
        var isSupine = pRotX < deg(-45); // bench press: facing up (-Z is toward head/shoulders)
        if (p.elbowPoleL) {
          p.elbowPoleL[0] += 0.34 * f;
          if (isProne) {
            p.elbowPoleL[2] += 0.42 * f;
          } else if (isSupine) {
            p.elbowPoleL[2] -= 0.42 * f;
          } else {
            // Seated press machine / dips: flare elbows wide & high
            p.elbowPoleL[1] += 0.36 * f;
            p.elbowPoleL[2] -= 0.14 * f;
          }
        }
        if (p.elbowPoleR) {
          p.elbowPoleR[0] -= 0.34 * f;
          if (isProne) {
            p.elbowPoleR[2] += 0.42 * f;
          } else if (isSupine) {
            p.elbowPoleR[2] -= 0.42 * f;
          } else {
            p.elbowPoleR[1] += 0.36 * f;
            p.elbowPoleR[2] -= 0.14 * f;
          }
        }
        return p;
      }
    },

    // 3. Hips lifting off bench / pad (bench press, skullcrushers, close-grip, leg curl, leg press, leg extension)
    hips_lift: {
      mutate: function (pose, t, ex) {
        var p = clonePose(pose);
        var w = repW(t);
        var pRotX = (p.pelvisRot && p.pelvisRot[0]) || 0;
        // Supine bench bridge (flat/incline bench press, skullcrushers): lift hips UP while pivoting shoulders & head
        // level ON TOP of the bench pad so the head NEVER sinks into the bench!
        if (pRotX < deg(-50)) {
          var isFlat = pRotX < deg(-75);
          var bLift = (isFlat ? 0.12 : 0.08) * w;
          if (p.pelvisPos) {
            p.pelvisPos[1] += bLift;
            if (!isFlat) p.pelvisPos[2] += 0.06 * w;
          }
          p.pelvisRot[0] -= deg(isFlat ? 13 : 9) * w;
          p.spineFlex = (p.spineFlex || 0) + deg(isFlat ? 14 : 10) * w;
          return p;
        }
        var lift = (ex && ex.equipment === "leg_ext_machine") ? 0.08 * w : 0.11 * w;
        if (p.pelvisPos) p.pelvisPos[1] += lift;
        p.spineFlex = (p.spineFlex || 0) - deg(18) * w;
        if (ex && ex.equipment === "leg_ext_machine") {
          if (p.handL) p.handL[1] += lift * 0.75;
          if (p.handR) p.handR[1] += lift * 0.75;
        }
        return p;
      }
    },

    // 4. Knees caving inward (valgus) during squats, lunges, leg press
    knee_valgus: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var w = repW(t);
        if (p.kneePoleL) p.kneePoleL[0] = p.kneePoleL[0] * (1 - 0.85 * w) + 0.02 * w;
        if (p.kneePoleR) p.kneePoleR[0] = p.kneePoleR[0] * (1 - 0.85 * w) - 0.02 * w;
        return p;
      }
    },

    // 5. Rounded lower back / spine flexion
    rounded_back: {
      mutate: function (pose, t, ex) {
        var p = clonePose(pose);
        var w = repW(t);
        var factor = 0.45 + 0.55 * w;
        p.spineFlex = (p.spineFlex || 0) + deg(34) * factor;
        p.headPitch = (p.headPitch || 0) + deg(14) * factor;
        if (ex && ex.equipment === "barbell" && !p.barbellPos && p.pelvisRot && p.pelvisRot[0] > deg(25)) {
          if (p.handL) { p.handL[2] += 0.035; p.handL[1] -= 0.04 * factor; }
          if (p.handR) { p.handR[2] += 0.035; p.handR[1] -= 0.04 * factor; }
        }
        return p;
      }
    },

    // 6. Momentum body swing (curls, raises, pulldowns, pullups, rows, hanging leg raise)
    body_swing: {
      mutate: function (pose, t, ex) {
        var p = clonePose(pose);
        var swing = Math.sin(t * Math.PI * 2);
        if (!p.pelvisRot) p.pelvisRot = [0, 0, 0];
        if (ex && ex.equipment === "pullup_bar") {
          // Kipping swing beneath fixed bar: keep hands locked on bar, swing hips & legs forward/back
          p.pelvisRot[0] += deg(-14) * swing;
          if (p.pelvisPos) {
            p.pelvisPos[2] += 0.12 * swing;
            p.pelvisPos[1] += 0.03 * Math.abs(swing);
          }
          if (p.footL) p.footL[2] += 0.18 * swing;
          if (p.footR) p.footR[2] += 0.18 * swing;
          return p;
        }
        // Chest-supported lever row: leaning strictly BACKWARD off the chest pad (never forward into the pad!)
        if (ex && ex.equipment === "lever_row_machine") {
          var pullW = repW(t);
          var leanBack = deg(-18) * pullW;
          p.pelvisRot[0] += leanBack;
          if (p.pelvisPos) p.pelvisPos[2] -= 0.06 * pullW;
          p.spineFlex = (p.spineFlex || 0) - deg(8) * pullW;
          return p;
        }
        var dAng = deg(-13) * swing;
        p.pelvisRot[0] += dAng;
        if (p.pelvisPos) p.pelvisPos[2] += 0.03 * swing;
        var shDz = 0.52 * Math.sin(dAng) + 0.03 * swing;
        if (p.handL) {
          p.handL[2] += shDz * 0.7;
          if (p.pelvisRot[0] > deg(30)) p.handL[1] -= 0.04 * Math.max(0, -swing);
        }
        if (p.handR) {
          p.handR[2] += shDz * 0.7;
          if (p.pelvisRot[0] > deg(30)) p.handR[1] -= 0.04 * Math.max(0, -swing);
        }
        return p;
      }
    },

    // 7. Elbows drifting forward / flaring out during isolation arm work
    elbows_drift: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var w = repW(t);
        if (p.elbowPoleL) {
          p.elbowPoleL[0] += 0.24 * w;
          p.elbowPoleL[2] += 0.42 * w;
          p.elbowPoleL[1] += 0.14 * w;
        }
        if (p.elbowPoleR) {
          p.elbowPoleR[0] -= 0.24 * w;
          p.elbowPoleR[2] += 0.42 * w;
          p.elbowPoleR[1] += 0.14 * w;
        }
        return p;
      }
    },

    // 8. Dropping elbows down (front squat)
    elbows_drop: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var w = repW(t);
        var f = 0.4 + 0.6 * w;
        // Drop elbows clearly DOWN & slightly outward while bar rolls forward off delts — zero forearm/shoulder clipping!
        if (p.elbowPoleL) { p.elbowPoleL[0] += 0.10 * f; p.elbowPoleL[1] -= 0.48 * f; p.elbowPoleL[2] -= 0.36 * f; }
        if (p.elbowPoleR) { p.elbowPoleR[0] -= 0.10 * f; p.elbowPoleR[1] -= 0.48 * f; p.elbowPoleR[2] -= 0.36 * f; }
        if (p.handL) { p.handL[2] += 0.075 * f; p.handL[1] -= 0.035 * f; }
        if (p.handR) { p.handR[2] += 0.075 * f; p.handR[1] -= 0.035 * f; }
        if (p.barbellPos) { p.barbellPos[2] += 0.075 * f; p.barbellPos[1] -= 0.035 * f; }
        if (p.pelvisRot) p.pelvisRot[0] += deg(14) * w;
        return p;
      }
    },

    // 9. Shoulders shrugged toward ears
    shrugged_shoulders: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var w = repW(t);
        var dh = 0.055 + 0.020 * w;
        p.shoulderShrug = dh;
        // Carry hands up proportionally with elevated shoulder girdle so arms never detach
        if (p.handL) p.handL[1] += dh * 0.72;
        if (p.handR) p.handR[1] += dh * 0.72;
        if (p.barbellPos) p.barbellPos[1] += dh * 0.72;
        return p;
      }
    },

    // 10. Lower back sagging down (plank, side plank, pushups, kneeling cable crunch)
    hips_sag: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var pulse = 0.75 + 0.25 * Math.sin(t * Math.PI * 2);
        // Kneeling exercise (cable crunch): shift hips back toward heels instead of pushing knees through floor
        if (p.kneePoleL && p.kneePoleL[1] < 0.15) {
          if (p.pelvisPos) {
            p.pelvisPos[2] -= 0.18 * pulse;
            p.pelvisPos[1] -= 0.03 * pulse;
          }
          p.spineFlex = (p.spineFlex || 0) - deg(16) * pulse;
          return p;
        }
        // Keep hips visibly sagging with lumbar arch while keeping straight legs & knees cleanly ABOVE floor
        if (p.pelvisPos) p.pelvisPos[1] = Math.max(0.22, p.pelvisPos[1] - 0.11 * pulse);
        if (p.pelvisRot) p.pelvisRot[0] += deg(8) * pulse;
        p.spineFlex = (p.spineFlex || 0) - deg(24) * pulse;
        if (p.kneePoleL && p.kneePoleL[1] > 0.2) p.kneePoleL[1] = Math.max(0.85, p.kneePoleL[1]);
        if (p.kneePoleR && p.kneePoleR[1] > 0.2) p.kneePoleR[1] = Math.max(0.85, p.kneePoleR[1]);
        return p;
      }
    },

    // 11. Hips too high (pike in plank / pushups)
    hips_high: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var pulse = 0.8 + 0.2 * Math.sin(t * Math.PI * 2);
        if (p.pelvisPos) p.pelvisPos[1] += 0.18 * pulse;
        p.spineFlex = (p.spineFlex || 0) + deg(22) * pulse;
        // Feet slide slightly closer during pike so legs stay planted on floor
        if (p.footL) p.footL[2] += 0.10 * pulse;
        if (p.footR) p.footR[2] += 0.10 * pulse;
        return p;
      }
    },

    // 12. Hyperextending lower back (deadlift, RDL, OHP, seated press, glute bridge, hyperextension, carry)
    overextend_back: {
      mutate: function (pose, t, ex) {
        var p = clonePose(pose);
        var w = repW(t);
        if (!p.pelvisRot) p.pelvisRot = [0, 0, 0];
        // Supine glute bridge: over-arch hips too high while keeping head/shoulders safely on floor
        if (p.pelvisRot[0] < deg(-60)) {
          if (p.pelvisPos) p.pelvisPos[1] += 0.10 * w;
          p.pelvisRot[0] += deg(10) * w;
          p.spineFlex = (p.spineFlex || 0) - deg(22) * w;
          if (p.handL) p.handL[1] += 0.10 * w;
          if (p.handR) p.handR[1] += 0.10 * w;
          return p;
        }
        // Eccentric-first hinge (RDL): hyperextension occurs at top lockout (1 - w)
        // Concentric-first pull (deadlift): hyperextension occurs only near top lockout (w > 0.6)
        var factor = w;
        if (ex && ex.poseAt) {
          var rot0 = (ex.poseAt(0).pelvisRot && ex.poseAt(0).pelvisRot[0]) || 0;
          var rotMid = (ex.poseAt(0.5).pelvisRot && ex.poseAt(0.5).pelvisRot[0]) || 0;
          if (rotMid > deg(60)) factor = Math.max(0, (0.45 - w) / 0.45);
          else if (rot0 > deg(45) && rotMid < deg(15)) factor = Math.max(0, (w - 0.55) / 0.45);
        }
        // Seated overhead press on backrest: hips slide FORWARD so lumbar detaches OFF backrest while shoulders/head stay clear!
        if (ex && ex.equipment === "dumbbells_bench_seated") {
          var fSeat = 0.45 + 0.55 * w;
          if (p.pelvisPos) p.pelvisPos[2] += 0.14 * fSeat;
          p.pelvisRot[0] -= deg(8) * fSeat;
          p.spineFlex = (p.spineFlex || 0) - deg(11) * fSeat;
          return p;
        }
        // Standing pull lockout hyperextension (deadlift / RDL): hips push forward while shoulders lean back
        if (ex && ex.equipment === "barbell" && p.handL && p.handL[1] < 1.1) {
          var dPull = deg(8) * factor;
          if (p.pelvisPos) p.pelvisPos[2] += 0.09 * factor;
          p.pelvisRot[0] -= dPull;
          p.spineFlex = (p.spineFlex || 0) - deg(15) * factor;
          if (p.handL) p.handL[2] += 0.10 * factor;
          if (p.handR) p.handR[2] += 0.10 * factor;
          return p;
        }
        var dRot = deg(11) * factor;
        var totalLean = dRot + deg(10) * factor;
        p.pelvisRot[0] -= dRot;
        p.spineFlex = (p.spineFlex || 0) - deg(16) * factor;
        var dz = -0.52 * Math.sin(totalLean);
        var dy = -0.52 * (1 - Math.cos(totalLean));
        if (p.handL) { p.handL[2] += dz; p.handL[1] += dy; }
        if (p.handR) { p.handR[2] += dz; p.handR[1] += dy; }
        if (p.barbellPos) { p.barbellPos[2] += dz; p.barbellPos[1] += dy; }
        return p;
      }
    },

    // 13. Barbell / dumbbells drifting away from shins (deadlift, RDL)
    bar_away: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var w = repW(t);
        var shift = 0.13 * (0.4 + 0.6 * w);
        if (p.handL) p.handL[2] += shift;
        if (p.handR) p.handR[2] += shift;
        if (p.barbellPos) p.barbellPos[2] += shift;
        p.spineFlex = (p.spineFlex || 0) + deg(14) * w;
        return p;
      }
    },

    // 14. Excessive forward lean (squats, lunges, carries, seated rows)
    forward_lean: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var w = repW(t);
        if (!p.pelvisRot) p.pelvisRot = [0, 0, 0];
        var dAng = deg(24) * (0.35 + 0.65 * w);
        p.pelvisRot[0] += dAng;
        // Carry chest-held weights (e.g. goblet squat) forward with leaning torso so arms stay clear of chest
        var pz = (p.pelvisPos && p.pelvisPos[2]) || 0;
        var dz = 0.40 * Math.sin(dAng);
        if (p.handL && p.handL[2] > pz + 0.08) {
          p.handL[2] += dz;
          p.handL[1] -= 0.12 * Math.sin(dAng);
        }
        if (p.handR && p.handR[2] > pz + 0.08) {
          p.handR[2] += dz;
          p.handR[1] -= 0.12 * Math.sin(dAng);
        }
        return p;
      }
    },

    // 15. Torso twisting / side lean (one-arm row, farmers walk, side plank)
    torso_twist: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var w = Math.sin(t * Math.PI * 2);
        p.spineTwist = deg(20) * w;
        p.spineSide = deg(11) * w;
        if (p.handL) p.handL[1] += 0.04 * Math.abs(w);
        if (p.handR) p.handR[1] += 0.04 * Math.abs(w);
        return p;
      }
    },

    // 16. Knees bending during standing calves / straight-leg exercises
    bent_knees: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        var w = repW(t);
        if (p.pelvisPos) p.pelvisPos[1] -= 0.14 * (0.5 + 0.5 * w);
        if (p.kneePoleL) p.kneePoleL[2] += 0.35;
        if (p.kneePoleR) p.kneePoleR[2] += 0.35;
        return p;
      }
    },

    // 17. Head / neck craning forward
    head_forward: {
      mutate: function (pose, t) {
        var p = clonePose(pose);
        p.headPitch = (p.headPitch || 0) + deg(34);
        p.spineFlex = (p.spineFlex || 0) + deg(14);
        return p;
      }
    }
  };

  window.GIGA_MISTAKE_MODS = MODS;

  function mk(id, type, title, cue, highlightMuscles) {
    return { id: id, type: type, title: title, cue: cue, highlightMuscles: highlightMuscles };
  }

  var MISTAKES_BY_SLUG = {
    // 1..12 LEGS
    leg_press: [
      mk("hips_lift", "hips_lift", "Таз отрывается от спинки", "Опускай платформу только до точки, где поясница остаётся прижатой", ["lower_back"]),
      mk("knee_valgus", "knee_valgus", "Колени заваливаются внутрь", "Держи колени строго по направлению носков", ["quads"]),
      mk("half_rom", "half_rom", "Неполная амплитуда", "Опускай платформу глубже, без коротких «полужимов»", ["quads", "glutes"])
    ],
    barbell_squat: [
      mk("knee_valgus", "knee_valgus", "Колени заваливаются внутрь", "Разводи колени чуть наружу по линии стоп", ["quads"]),
      mk("rounded_back", "rounded_back", "Округление поясницы", "Держи грудь раскрытой и пресс в напряжении", ["lower_back"]),
      mk("half_rom", "half_rom", "Недосед выше параллели", "Опускайся до параллели бёдер с полом", ["quads", "glutes"])
    ],
    goblet_squat: [
      mk("knee_valgus", "knee_valgus", "Колени сводятся внутрь", "Толкай колени в стороны, локти идут между ними", ["quads"]),
      mk("forward_lean", "forward_lean", "Сильный завал корпуса вперёд", "Удерживай грудь высоко, а вес на всей стопе", ["lower_back"]),
      mk("half_rom", "half_rom", "Неглубокий присед", "Садись минимум до параллели бёдер", ["quads", "glutes"])
    ],
    front_squat: [
      mk("elbows_drop", "elbows_drop", "Локти падают вниз", "Держи локти высоко, иначе гриф скатывается вперёд", ["front_delts", "upper_back"]),
      mk("knee_valgus", "knee_valgus", "Колени заваливаются внутрь", "Веди колени строго по линии стоп", ["quads"]),
      mk("half_rom", "half_rom", "Неполная глубина", "Опускайся глубже, сохраняя вертикальный корпус", ["quads"])
    ],
    bulgarian_split_squat: [
      mk("knee_valgus", "knee_valgus", "Колено опорной ноги уходит внутрь", "Стабилизируй колено над серединой стопы", ["quads"]),
      mk("forward_lean", "forward_lean", "Чрезмерный наклон корпуса", "Сохраняй лишь лёгкий контролируемый наклон", ["lower_back"]),
      mk("half_rom", "half_rom", "Короткая амплитуда", "Опускайся до параллели переднего бедра с полом", ["quads", "glutes"])
    ],
    dumbbell_lunges: [
      mk("knee_valgus", "knee_valgus", "Завал переднего колена внутрь", "Удерживай колено строго по линии стопы", ["quads"]),
      mk("forward_lean", "forward_lean", "Наклон корпуса вперёд", "Держи спину прямой, взгляд вперёд", ["lower_back"]),
      mk("half_rom", "half_rom", "Мелкий шаг и полувыпад", "Опускай оба колена примерно до 90°", ["quads", "glutes"])
    ],
    barbell_rdl: [
      mk("rounded_back", "rounded_back", "Округление спины", "Сведи лопатки и держи нейтральную поясницу", ["lower_back"]),
      mk("bar_away", "bar_away", "Гриф уходит далеко от ног", "Веди штангу вплотную вдоль бёдер и голеней", ["lower_back"]),
      mk("overextend_back", "overextend_back", "Переразгибание поясницы наверху", "Выпрямляйся за счёт сжатия ягодиц, без откидывания назад", ["lower_back"])
    ],
    dumbbell_rdl: [
      mk("rounded_back", "rounded_back", "Округление поясницы", "Отводи таз назад с идеально ровной спиной", ["lower_back"]),
      mk("bar_away", "bar_away", "Гантели отходят от бёдер", "Веди гантели близко к передней поверхности ног", ["lower_back"]),
      mk("half_rom", "half_rom", "Неполный наклон", "Опускайся до отчётливого растяжения бицепса бедра", ["hamstrings", "glutes"])
    ],
    deadlift: [
      mk("rounded_back", "rounded_back", "Тяга с круглой спиной", "Выпрями спину и натяни широчайшие перед съёмом", ["lower_back"]),
      mk("bar_away", "bar_away", "Штанга отходит от голеней", "Веди гриф строго вертикально вплотную к ногам", ["lower_back"]),
      mk("overextend_back", "overextend_back", "Откидывание назад в верхней точке", "Завершай подъём сжатием ягодиц в прямой стойке", ["lower_back"])
    ],
    lying_leg_curl: [
      mk("hips_lift", "hips_lift", "Таз отрывается от скамьи", "Прижми бёдра и таз к подушке на всём движении", ["lower_back"]),
      mk("half_rom", "half_rom", "Неполное сгибание", "Подводи валик ближе к ягодицам без рывка", ["hamstrings"]),
      mk("head_forward", "head_forward", "Подъём груди и рывок корпусом", "Держи корпус и шею в нейтральном положении", ["upper_back"])
    ],
    leg_extension: [
      mk("half_rom", "half_rom", "Недоразгибание в верхней точке", "Выпрямляй ноги полностью с секундной паузой наверху", ["quads"]),
      mk("hips_lift", "hips_lift", "Таз приподнимается со скамьи", "Держись за рукоятки и прижимай таз к сиденью", ["lower_back"]),
      mk("body_swing", "body_swing", "Рывок корпусом на старте", "Начинай движение плавно, без инерции", ["abs"])
    ],
    glute_bridge: [
      mk("overextend_back", "overextend_back", "Переразгибание в пояснице", "Останавливайся на прямой линии от плеч до колен", ["lower_back"]),
      mk("half_rom", "half_rom", "Неполный подъём таза", "Выводи таз до полного разгибания и сжимай ягодицы", ["glutes"]),
      mk("knee_valgus", "knee_valgus", "Колени сводятся внутрь", "Держи колени на ширине стоп", ["quads"])
    ],

    // 13..15 CALVES
    seated_calf_raise: [
      mk("half_rom", "half_rom", "Короткие пружинящие рывки", "Опускай пятки до полного растяжения и поднимай до максимума", ["calves"]),
      mk("body_swing", "body_swing", "Раскачка корпусом", "Корпус неподвижен, работают только икры", ["lower_back"])
    ],
    standing_calf_raise: [
      mk("bent_knees", "bent_knees", "Сгибание коленей", "Держи колени почти прямыми, не приседай", ["quads"]),
      mk("half_rom", "half_rom", "Неполная амплитуда", "Пауза наверху и глубокое растяжение пяток внизу", ["calves"]),
      mk("body_swing", "body_swing", "Раскачка корпусом", "Поднимайся строго вертикально вверх", ["lower_back"])
    ],
    leg_press_calf_raise: [
      mk("half_rom", "half_rom", "Слишком короткое движение", "Работай всей амплитудой голеностопа с паузой", ["calves"]),
      mk("hips_lift", "hips_lift", "Отрыв таза и помощь бёдрами", "Колени и таз зафиксированы, двигаются только носки", ["lower_back"])
    ],

    // 16..23 CHEST
    bench_press: [
      mk("flared_elbows", "flared_elbows", "Локти разведены в стороны", "Держи локти под углом ~45° к корпусу, чтобы беречь плечи", ["front_delts", "side_delts"]),
      mk("half_rom", "half_rom", "Вниз только наполовину", "Опускай гриф под контролем до лёгкого касания груди", ["chest"]),
      mk("hips_lift", "hips_lift", "Таз отрывается от скамьи", "Ягодицы всегда плотно прижаты к скамье", ["lower_back"])
    ],
    incline_dumbbell_press: [
      mk("flared_elbows", "flared_elbows", "Локти разведены под 90°", "Отводи локти чуть вперёд под 45° к корпусу", ["front_delts", "side_delts"]),
      mk("half_rom", "half_rom", "Неполное опускание", "Опускай гантели до уровня верха груди для растяжения", ["chest"]),
      mk("hips_lift", "hips_lift", "Отрыв таза и сильный прогиб", "Держи спину и таз прижатыми к скамье", ["lower_back"])
    ],
    flat_dumbbell_press: [
      mk("flared_elbows", "flared_elbows", "Локти разведены в стороны", "Держи предплечья вертикально, локти под 45°", ["front_delts", "side_delts"]),
      mk("half_rom", "half_rom", "Вниз только наполовину", "Опускай гантели до уровня груди", ["chest"]),
      mk("hips_lift", "hips_lift", "Таз отрывается от скамьи", "Стопы устойчиво на полу, таз на скамье", ["lower_back"])
    ],
    chest_press_machine: [
      mk("flared_elbows", "flared_elbows", "Локти задраны слишком высоко", "Опусти локти чуть ниже линии плеч", ["front_delts"]),
      mk("half_rom", "half_rom", "Короткая амплитуда", "Отводи рукояти до комфортного растяжения груди", ["chest"]),
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи поднимаются к ушам", "Опусти и сведи лопатки к спинке тренажёра", ["traps"])
    ],
    pec_deck: [
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи подняты к ушам", "Опусти плечи вниз и прижми лопатки к спинке", ["traps"]),
      mk("half_rom", "half_rom", "Недосведение перед грудью", "Своди руки полностью с короткой паузой в центре", ["chest"]),
      mk("forward_lean", "forward_lean", "Отрыв спины от спинки", "Держи грудную клетку прижатой к спинке", ["lower_back"])
    ],
    dips: [
      mk("flared_elbows", "flared_elbows", "Локти расходятся строго в стороны", "Веди локти назад-вбок под углом ~45°", ["front_delts"]),
      mk("half_rom", "half_rom", "Неполное опускание", "Опускайся до параллели плеча с полом", ["chest", "triceps"]),
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи проваливаются к ушам", "Активно отталкивайся от брусьев, плечи вниз", ["traps"])
    ],
    pushups: [
      mk("hips_sag", "hips_sag", "Поясница провисает вниз", "Напряги пресс и ягодицы, держи корпус прямой линией", ["lower_back"]),
      mk("flared_elbows", "flared_elbows", "Локти разведены на 90°", "Располагай локти под 45° к корпусу", ["front_delts"]),
      mk("half_rom", "half_rom", "Неполное опускание", "Опускайся грудью почти до касания пола", ["chest"])
    ],
    cable_crossover: [
      mk("body_swing", "body_swing", "Раскачка корпусом", "Зафиксируй корпус в разножке, работают только руки", ["lower_back"]),
      mk("half_rom", "half_rom", "Неполное сведение", "Своди кисти перед грудью с паузой", ["chest"]),
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи задраны вверх", "Опусти плечи вниз и держи грудь раскрытой", ["traps"])
    ],

    // 24..32 BACK
    pullups: [
      mk("half_rom", "half_rom", "Неполная амплитуда", "Выпрямляй руки внизу и тянись грудью к перекладине", ["lats"]),
      mk("body_swing", "body_swing", "Раскачка и рывки ногами", "Напряги пресс и подтягивайся плавно без инерции", ["abs", "lower_back"]),
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи зажаты у ушей", "Опусти лопатки вниз перед началом тяги", ["traps"])
    ],
    lat_pulldown: [
      mk("body_swing", "body_swing", "Сильное отклонение назад", "Удерживай корпус почти вертикально", ["lower_back"]),
      mk("half_rom", "half_rom", "Тяга только до уровня лба", "Доводи рукоять до верхней части груди", ["lats"]),
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи задраны вверх", "Начинай движение с опускания лопаток вниз", ["traps"])
    ],
    seated_cable_row: [
      mk("rounded_back", "rounded_back", "Округление поясницы", "Держи спину ровной и грудь раскрытой", ["lower_back"]),
      mk("body_swing", "body_swing", "Раскачка корпусом назад-вперёд", "Корпус стабилен, тяни локтями и лопатками", ["lower_back"]),
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи подняты к ушам", "Опусти плечи вниз и своди лопатки к центру", ["traps"])
    ],
    barbell_row: [
      mk("rounded_back", "rounded_back", "Округление спины", "Сохраняй прогиб в пояснице и напряжённый кор", ["lower_back"]),
      mk("body_swing", "body_swing", "Подъём корпуса рывком", "Угол наклона корпуса остаётся постоянным", ["lower_back"]),
      mk("half_rom", "half_rom", "Недотягивание грифа", "Веди гриф до касания низа живота", ["lats", "upper_back"])
    ],
    one_arm_dumbbell_row: [
      mk("torso_twist", "torso_twist", "Разворот корпуса за гантелью", "Плечи и таз остаются параллельны полу", ["obliques", "lower_back"]),
      mk("rounded_back", "rounded_back", "Круглая спина", "Вытяни спину в прямую линию от таза до макушки", ["lower_back"]),
      mk("half_rom", "half_rom", "Неполная тяга", "Веди локоть к поясу и плавно растягивай спину внизу", ["lats"])
    ],
    lever_row: [
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи подняты вверх", "Опусти плечи вниз и своди лопатки назад", ["traps"]),
      mk("half_rom", "half_rom", "Короткая амплитуда", "Тяни локти максимально назад с паузой", ["upper_back", "lats"]),
      mk("body_swing", "body_swing", "Отрыв груди от подушки", "Грудь постоянно прижата к упору", ["lower_back"])
    ],
    hyperextension: [
      mk("overextend_back", "overextend_back", "Сильный переразгиб наверху", "Поднимайся ровно до прямой линии тела", ["lower_back"]),
      mk("rounded_back", "rounded_back", "Округление спины внизу", "Двигайся в тазобедренном суставе с ровной спиной", ["lower_back"]),
      mk("half_rom", "half_rom", "Слишком короткий наклон", "Опускай корпус ниже под контролем", ["glutes", "hamstrings"])
    ],
    dumbbell_shrugs: [
      mk("half_rom", "half_rom", "Неполный подъём плеч", "Поднимай плечи максимально высоко с паузой 1 сек", ["traps"]),
      mk("head_forward", "head_forward", "Голова выдвигается вперёд", "Держи шею ровно и взгляд перед собой", ["traps"]),
      mk("body_swing", "body_swing", "Помощь корпусом и рывки", "Двигаются только плечи строго вверх-вниз", ["lower_back"])
    ],
    dead_hang: [
      mk("shrugged_shoulders", "shrugged_shoulders", "Полностью проваленные плечи", "Слегка подтяни лопатки вниз для активного виса", ["traps"]),
      mk("body_swing", "body_swing", "Раскачка корпуса", "Собери пресс и держи тело спокойно", ["abs"])
    ],

    // 33..37 SHOULDERS
    seated_dumbbell_press: [
      mk("overextend_back", "overextend_back", "Отрыв поясницы от спинки", "Прижми спину и напряги пресс на всём движении", ["lower_back"]),
      mk("half_rom", "half_rom", "Неполное опускание гантелей", "Опускай гантели до уровня ушей/плеч", ["front_delts", "side_delts"]),
      mk("flared_elbows", "flared_elbows", "Локти слишком далеко назад", "Держи локти чуть впереди плоскости туловища", ["front_delts"])
    ],
    overhead_barbell_press: [
      mk("overextend_back", "overextend_back", "Сильный прогиб в пояснице", "Сожми ягодицы и пресс, не отклоняйся назад", ["lower_back"]),
      mk("half_rom", "half_rom", "Неполная амплитуда", "Опускай к ключицам и выпрямляй над макушкой", ["front_delts", "side_delts"]),
      mk("bar_away", "bar_away", "Гриф уходит далеко вперёд", "Веди штангу максимально близко к лицу вертикально вверх", ["front_delts"])
    ],
    lateral_raises: [
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи поднимаются к ушам", "Держи плечи опущенными, работай средними дельтами", ["traps"]),
      mk("body_swing", "body_swing", "Раскачка корпусом", "Поднимай гантели плавно без читинга спиной", ["lower_back"]),
      mk("half_rom", "half_rom", "Подъём только до половины", "Доводи локти до уровня плеч", ["side_delts"])
    ],
    bent_over_lateral_raises: [
      mk("body_swing", "body_swing", "Выпрямление корпуса рывком", "Держи корпус неподвижным в наклоне", ["lower_back"]),
      mk("rounded_back", "rounded_back", "Округление поясницы", "Сохраняй нейтральный прогиб спины", ["lower_back"]),
      mk("half_rom", "half_rom", "Короткое разведение", "Поднимай локти до линии спины с паузой", ["rear_delts"])
    ],
    cable_upright_row: [
      mk("shrugged_shoulders", "shrugged_shoulders", "Задирание плеч вместо локтей", "Веди движение локтями в стороны, плечи вниз", ["traps"]),
      mk("body_swing", "body_swing", "Отклонение корпуса назад", "Держи корпус прямо и стабильно", ["lower_back"]),
      mk("half_rom", "half_rom", "Неполный подъём", "Тяни рукоять до уровня верха груди", ["side_delts"])
    ],

    // 38..43 ARMS
    dumbbell_curls: [
      mk("body_swing", "body_swing", "Раскачка корпусом", "Спина неподвижна, сгибай руки только бицепсом", ["lower_back"]),
      mk("elbows_drift", "elbows_drift", "Локти уходят далеко вперёд", "Прижми локти к бокам на всём движении", ["front_delts"]),
      mk("half_rom", "half_rom", "Неполное разгибание внизу", "Опускай гантели почти до прямых рук", ["biceps"])
    ],
    barbell_curls: [
      mk("body_swing", "body_swing", "Читинг поясницей", "Не отклоняйся назад при подъёме штанги", ["lower_back"]),
      mk("elbows_drift", "elbows_drift", "Локти уходят вперёд", "Зафиксируй локти у корпуса", ["front_delts"]),
      mk("half_rom", "half_rom", "Короткая амплитуда", "Полностью опускай и поднимай гриф под контролем", ["biceps"])
    ],
    hammer_curls: [
      mk("body_swing", "body_swing", "Раскачка корпусом", "Держи корпус ровно, без инерции", ["lower_back"]),
      mk("elbows_drift", "elbows_drift", "Локти гуляют вперёд-вбок", "Прижми локти к корпусу", ["front_delts"]),
      mk("half_rom", "half_rom", "Неполное опускание", "Разгибай руки полностью в нижней точке", ["biceps", "forearms"])
    ],
    triceps_pushdown: [
      mk("elbows_drift", "elbows_drift", "Локти отрываются от корпуса", "Прижми локти к бокам — двигаются только предплечья", ["front_delts"]),
      mk("body_swing", "body_swing", "Наваливание корпусом на рукоять", "Не дави весом тела, разгибай руки трицепсом", ["lower_back"]),
      mk("half_rom", "half_rom", "Неполное разгибание вниз", "Выпрямляй руки полностью в нижней точке", ["triceps"])
    ],
    skullcrushers: [
      mk("elbows_drift", "elbows_drift", "Локти расходятся в стороны", "Держи локти на ширине плеч и неподвижно", ["front_delts"]),
      mk("half_rom", "half_rom", "Неполное опускание", "Опускай гриф под контролем ко лбу", ["triceps"]),
      mk("hips_lift", "hips_lift", "Таз отрывается от скамьи", "Корпус и таз прижаты к скамье", ["lower_back"])
    ],
    close_grip_bench: [
      mk("flared_elbows", "flared_elbows", "Локти уходят широко в стороны", "Веди локти близко к корпусу для акцента на трицепс", ["front_delts"]),
      mk("half_rom", "half_rom", "Вниз только наполовину", "Опускай гриф до касания низа груди", ["triceps", "chest"]),
      mk("hips_lift", "hips_lift", "Таз отрывается от скамьи", "Ягодицы прижаты к скамье, стопы на полу", ["lower_back"])
    ],

    // 44..50 CORE & CARRIES
    plank: [
      mk("hips_sag", "hips_sag", "Поясница провисает вниз", "Подкрути таз и сильно напряги пресс с ягодицами", ["lower_back"]),
      mk("hips_high", "hips_high", "Таз задран слишком высоко", "Вытяни тело в одну прямую линию от пяток до макушки", ["abs"]),
      mk("head_forward", "head_forward", "Голова опущена вниз", "Смотри в пол перед руками, шея на линии спины", ["traps"])
    ],
    weighted_crunch: [
      mk("half_rom", "half_rom", "Отрывается только голова", "Скручивай именно грудной отдел и отрывай лопатки", ["abs"]),
      mk("head_forward", "head_forward", "Подбородок прижат к груди", "Не тяни шею, смотри по диагонали вверх", ["traps"])
    ],
    hanging_leg_raise: [
      mk("body_swing", "body_swing", "Сильная раскачка корпусом", "Зафиксируй корпус и поднимай ноги без инерции", ["lower_back"]),
      mk("half_rom", "half_rom", "Подъём ног слишком низко", "Поднимай минимум до параллели с подкруткой таза", ["abs"]),
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи провисают к ушам", "Держи активный вис, опустив лопатки", ["traps"])
    ],
    cable_crunch: [
      mk("half_rom", "half_rom", "Слишком короткое скручивание", "Тяни локти глубже к коленям, скручивая позвоночник", ["abs"]),
      mk("hips_sag", "hips_sag", "Таз садится на пятки", "Бёдра вертикальны, таз остаётся на месте", ["glutes"])
    ],
    farmers_walk: [
      mk("torso_twist", "torso_twist", "Раскачка из стороны в сторону", "Напряги пресс и иди ровными короткими шагами", ["obliques", "lower_back"]),
      mk("forward_lean", "forward_lean", "Сутулость и наклон вперёд", "Расправь грудь и сведи лопатки", ["upper_back"]),
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи задраны вверх", "Оттяни плечи вниз, держи шею свободной", ["traps"])
    ],
    front_rack_carry: [
      mk("overextend_back", "overextend_back", "Отклонение назад и прогиб", "Собери пресс, удерживай рёбра над тазом", ["lower_back"]),
      mk("torso_twist", "torso_twist", "Завал корпуса вбок", "Шагай ровно, не раскачивая плечи", ["obliques"]),
      mk("shrugged_shoulders", "shrugged_shoulders", "Плечи подняты к ушам", "Локти прижаты, плечи опущены", ["traps"])
    ],
    side_plank: [
      mk("hips_sag", "hips_sag", "Таз проваливается к полу", "Держи таз высоко в одной линии с плечами и стопами", ["obliques", "lower_back"]),
      mk("torso_twist", "torso_twist", "Завал плеча вперёд", "Плечи и таз строго в вертикальной плоскости", ["obliques"])
    ]
  };

  var EX = window.GIGA_EXERCISES || {};
  Object.keys(MISTAKES_BY_SLUG).forEach(function (slug) {
    if (EX[slug]) {
      EX[slug].mistakes = MISTAKES_BY_SLUG[slug];
    }
  });
})();
