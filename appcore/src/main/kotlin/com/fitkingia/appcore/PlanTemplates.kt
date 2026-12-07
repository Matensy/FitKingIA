package com.fitkingia.appcore

import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.ExerciseId
import java.time.DayOfWeek
import java.time.DayOfWeek.*

/**
 * Modelos prontos para começar um plano: estruturas clássicas e de uso comum (corpo inteiro, superior/inferior,
 * empurrar/puxar/pernas, força com barra, em casa). Não são prescrição do motor nem "o melhor treino": são um
 * ponto de partida que a pessoa edita. Depois de escolhido, o app analisa volume e tempo como em qualquer plano.
 */
object PlanTemplates {
    data class Template(
        val id: String,
        val name: String,
        val summary: String,
        val level: String,
        val daysPerWeek: Int,
        /** Equipamento em palavras ("academia", "halteres", "nada"). */
        val equipment: String,
        val days: List<TDay>,
    )

    data class TDay(val name: String, val day: DayOfWeek?, val items: List<TItem>)

    data class TItem(
        val id: String, val sets: Int, val repsMin: Int, val repsMax: Int, val rest: Int,
        val rir: Int = 2, val superset: String? = null, val note: String? = null, val holdMin: Int? = null, val holdMax: Int? = null,
    )

    private fun i(id: String, sets: Int, reps: IntRange, rest: Int = 90, rir: Int = 2, ss: String? = null, note: String? = null) =
        TItem(id, sets, reps.first, reps.last, rest, rir, ss, note)

    private fun hold(id: String, sets: Int, seconds: IntRange, rest: Int = 60) = TItem(id, sets, 8, 12, rest, 2, holdMin = seconds.first, holdMax = seconds.last)

    val all: List<Template> = listOf(
        Template(
            "fullbody_abc", "Corpo inteiro A/B/C", "Três treinos de corpo inteiro na semana, cada um com um exercício principal diferente. Bom para começar ou voltar a treinar.",
            "Iniciante", 3, "academia",
            listOf(
                TDay("Treino A", MONDAY, listOf(
                    i("barbell_back_squat", 3, 6..10, 150), i("dumbbell_bench_press", 3, 8..12, 120), i("seated_cable_row", 3, 8..12, 120),
                    i("dumbbell_lateral_raise", 2, 12..15, 60), hold("plank", 3, 20..45),
                )),
                TDay("Treino B", WEDNESDAY, listOf(
                    i("romanian_deadlift", 3, 6..10, 150), i("lat_pulldown", 3, 8..12, 120), i("dumbbell_shoulder_press", 3, 8..12, 120),
                    i("leg_press", 2, 10..15, 120), i("dumbbell_curl", 2, 10..15, 60), i("cable_triceps_pushdown", 2, 10..15, 60),
                )),
                TDay("Treino C", FRIDAY, listOf(
                    i("leg_press", 3, 8..12, 120), i("incline_dumbbell_press", 3, 8..12, 120), i("one_arm_dumbbell_row", 3, 8..12, 90),
                    i("dumbbell_hip_thrust", 3, 8..12, 120), i("lying_or_seated_leg_curl", 2, 10..15, 60), i("standing_calf_raise_machine", 2, 10..15, 60),
                )),
            ),
        ),
        Template(
            "strength_ab", "Força com barra A/B (5 × 5)", "Dois treinos alternados com poucos exercícios de barra e progressão de carga a cada treino. Foco em força; pede técnica boa nos básicos.",
            "Iniciante a intermediário", 3, "barra e anilhas",
            listOf(
                TDay("Treino A", MONDAY, listOf(
                    i("barbell_back_squat", 5, 5..5, 180, 2), i("barbell_bench_press", 5, 5..5, 180, 2), i("barbell_row", 5, 5..5, 150, 2),
                )),
                TDay("Treino B", WEDNESDAY, listOf(
                    i("barbell_back_squat", 5, 5..5, 180, 2), i("barbell_overhead_press", 5, 5..5, 180, 2), i("conventional_deadlift", 1, 5..5, 180, 2, note = "Uma série pesada depois do aquecimento"),
                )),
                TDay("Treino A (de novo)", FRIDAY, listOf(
                    i("barbell_back_squat", 5, 5..5, 180, 2), i("barbell_bench_press", 5, 5..5, 180, 2), i("barbell_row", 5, 5..5, 150, 2),
                )),
            ),
        ),
        Template(
            "upper_lower", "Superior/Inferior 4×", "Quatro treinos: dois de parte de cima e dois de inferiores (glúteos, coxas e panturrilha). Cada músculo duas vezes por semana.",
            "Intermediário", 4, "academia",
            listOf(
                TDay("Superior A", MONDAY, listOf(
                    i("barbell_bench_press", 3, 6..10, 150), i("barbell_row", 3, 6..10, 150), i("dumbbell_shoulder_press", 3, 8..12, 120),
                    i("lat_pulldown", 3, 8..12, 90), i("ez_bar_curl", 2, 10..12, 60, ss = "A"), i("cable_triceps_pushdown", 2, 10..12, 60, ss = "A"),
                )),
                TDay("Inferiores A", TUESDAY, listOf(
                    i("barbell_back_squat", 3, 6..10, 180), i("romanian_deadlift", 3, 8..10, 150), i("leg_press", 2, 10..15, 120),
                    i("lying_or_seated_leg_curl", 3, 10..15, 60), i("standing_calf_raise_machine", 3, 10..15, 60),
                )),
                TDay("Superior B", THURSDAY, listOf(
                    i("incline_dumbbell_press", 3, 8..12, 120), i("seated_cable_row", 3, 8..12, 120), i("pull_up", 3, 6..10, 120),
                    i("dumbbell_lateral_raise", 3, 12..15, 60), i("face_pull", 2, 12..15, 60), i("hammer_curl", 2, 10..12, 60),
                )),
                TDay("Inferiores B", FRIDAY, listOf(
                    i("barbell_hip_thrust", 3, 8..12, 120), i("bulgarian_split_squat", 3, 8..12, 90), i("leg_extension", 3, 10..15, 60),
                    i("lying_or_seated_leg_curl", 3, 10..15, 60), i("seated_calf_raise", 3, 12..15, 60), hold("plank", 2, 30..45),
                )),
            ),
        ),
        Template(
            "ppl", "Empurrar/Puxar/Pernas 3×", "Peito, ombros e tríceps num dia; costas e bíceps no outro; pernas completas no terceiro.",
            "Intermediário", 3, "academia",
            listOf(
                TDay("Empurrar", MONDAY, listOf(
                    i("barbell_bench_press", 3, 6..10, 150), i("incline_dumbbell_press", 3, 8..12, 120), i("machine_shoulder_press", 3, 8..12, 90),
                    i("cable_lateral_raise", 3, 12..15, 60), i("overhead_cable_triceps_extension", 3, 10..12, 60),
                )),
                TDay("Puxar", WEDNESDAY, listOf(
                    i("lat_pulldown", 3, 8..12, 120), i("barbell_row", 3, 6..10, 150), i("seated_cable_row", 3, 10..12, 90),
                    i("face_pull", 3, 12..15, 60), i("ez_bar_curl", 3, 8..12, 60), i("hammer_curl", 2, 10..12, 60),
                )),
                TDay("Pernas", FRIDAY, listOf(
                    i("barbell_back_squat", 3, 6..10, 180), i("romanian_deadlift", 3, 8..10, 150), i("leg_press", 3, 10..15, 120),
                    i("lying_or_seated_leg_curl", 3, 10..15, 60), i("standing_calf_raise_machine", 3, 10..15, 60), i("cable_crunch", 2, 10..15, 60),
                )),
            ),
        ),
        Template(
            "glutes_focus", "Foco em glúteos 4×", "Dois dias de inferiores com ênfase em glúteos (elevação pélvica, búlgaro, abdutora) e dois de superior para manter o resto.",
            "Iniciante a intermediário", 4, "academia",
            listOf(
                TDay("Inferiores A (glúteos)", MONDAY, listOf(
                    i("barbell_hip_thrust", 4, 8..12, 120), i("bulgarian_split_squat", 3, 8..12, 90), i("romanian_deadlift", 3, 8..10, 120),
                    i("hip_abduction_machine", 3, 12..20, 60), i("cable_glute_kickback", 2, 12..15, 45),
                )),
                TDay("Superior A", TUESDAY, listOf(
                    i("lat_pulldown", 3, 8..12, 90), i("dumbbell_bench_press", 3, 8..12, 90), i("seated_cable_row", 3, 10..12, 90),
                    i("dumbbell_lateral_raise", 3, 12..15, 60), i("dumbbell_curl", 2, 10..12, 60, ss = "A"), i("cable_triceps_pushdown", 2, 10..12, 60, ss = "A"),
                )),
                TDay("Inferiores B (glúteos)", THURSDAY, listOf(
                    i("leg_press", 3, 10..15, 120, note = "Pés mais altos na plataforma"), i("machine_hip_thrust", 3, 10..15, 90),
                    i("walking_lunge", 3, 10..12, 90), i("lying_or_seated_leg_curl", 3, 10..15, 60), i("hip_abduction_machine", 3, 15..20, 45),
                    i("standing_calf_raise_machine", 2, 10..15, 60),
                )),
                TDay("Superior B", FRIDAY, listOf(
                    i("machine_chest_press", 3, 8..12, 90), i("one_arm_dumbbell_row", 3, 8..12, 90), i("machine_shoulder_press", 3, 8..12, 90),
                    i("face_pull", 2, 12..15, 60), hold("plank", 3, 30..45),
                )),
            ),
        ),
        Template(
            "dumbbells_only", "Só halteres 3×", "Corpo inteiro com um par de halteres e um banco. Serve para academia de prédio ou em casa.",
            "Iniciante", 3, "halteres e banco",
            listOf(
                TDay("Treino A", MONDAY, listOf(
                    i("goblet_squat", 3, 10..15, 90), i("dumbbell_bench_press", 3, 8..12, 90), i("one_arm_dumbbell_row", 3, 8..12, 90),
                    i("dumbbell_lateral_raise", 2, 12..15, 60), hold("plank", 3, 20..45),
                )),
                TDay("Treino B", WEDNESDAY, listOf(
                    i("dumbbell_romanian_deadlift", 3, 8..12, 90), i("dumbbell_shoulder_press", 3, 8..12, 90), i("chest_supported_dumbbell_row", 3, 10..12, 90),
                    i("dumbbell_split_squat", 2, 10..12, 60), i("hammer_curl", 2, 10..12, 60, ss = "A"), i("dumbbell_overhead_triceps_extension", 2, 10..12, 60, ss = "A"),
                )),
                TDay("Treino C", FRIDAY, listOf(
                    i("bulgarian_split_squat", 3, 8..12, 90), i("incline_dumbbell_press", 3, 8..12, 90), i("one_arm_dumbbell_row", 3, 10..12, 90),
                    i("dumbbell_hip_thrust", 3, 10..15, 90), i("dumbbell_calf_raise", 2, 12..15, 45), i("dead_bug", 2, 8..12, 45),
                )),
            ),
        ),
        Template(
            "home_bodyweight", "Em casa, sem equipamento 3×", "Só o peso do corpo, uma toalha e uma porta firme. Para quando não dá para ir à academia.",
            "Iniciante", 3, "nada",
            listOf(
                TDay("Treino A", MONDAY, listOf(
                    i("bodyweight_squat", 3, 12..20, 60), i("push_up", 3, 6..15, 90), i("towel_door_row", 3, 8..15, 90),
                    i("glute_bridge", 3, 12..20, 60), hold("plank", 3, 20..45),
                )),
                TDay("Treino B", WEDNESDAY, listOf(
                    i("reverse_lunge_bodyweight", 3, 8..12, 60), i("pike_push_up", 3, 6..12, 90), i("towel_door_row_single", 3, 8..12, 60),
                    i("single_leg_glute_bridge", 3, 8..12, 60), i("dead_bug", 3, 8..12, 45),
                )),
                TDay("Treino C", FRIDAY, listOf(
                    i("split_squat_bodyweight", 3, 10..15, 60), i("incline_push_up", 3, 10..20, 60), i("towel_door_row", 3, 10..15, 60),
                    i("bodyweight_calf_raise", 3, 15..25, 45), i("prone_t_raise", 2, 10..15, 45), hold("side_plank", 2, 15..30),
                )),
            ),
        ),
    )

    /** O modelo como rascunho, só com exercícios que existem no banco. */
    fun draft(t: Template, kb: KnowledgeBase): PlanDraft {
        val d = PlanDraft(name = t.name, notes = "Modelo \"${t.name}\" do app — ajuste à vontade.")
        t.days.forEach { day ->
            val items = day.items.filter { kb.exerciseOrNull(ExerciseId(it.id)) != null }.map { it ->
                val ex = kb.exercise(ExerciseId(it.id))
                PlanItem(
                    ex.id, it.sets, it.repsMin, it.repsMax, it.rir, it.rest, it.superset, it.note,
                    holdMin = if (ex.timed) it.holdMin ?: 20 else null, holdMax = if (ex.timed) it.holdMax ?: 45 else null,
                )
            }
            d.days += PlanDay(d.newDayKey(), day.name, day.day, items.toMutableList())
        }
        return d
    }

    fun byId(id: String): Template? = all.firstOrNull { it.id == id }
}
