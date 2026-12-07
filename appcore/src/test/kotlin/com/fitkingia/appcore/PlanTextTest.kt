package com.fitkingia.appcore

import com.fitkingia.core.knowledge.KnowledgeBase
import java.time.DayOfWeek.*
import kotlin.test.*

/** Leitura de treino colado: o texto manda (nomes, séries, técnicas, cardio); o banco só dá o exercício. */
class PlanTextTest {
    private val kb: KnowledgeBase = TestEnv().kb

    private fun parse(text: String) = PlanText.parse(text.trimIndent(), kb, "Teste")
    private fun only(text: String): PlanItem = parse(text).draft.days.single().items.single()
    private fun id(item: PlanItem) = item.exerciseId.value

    @Test fun `treino do usuario colado do whatsapp vira o plano exato`() {
        val text = javaClass.getResource("/planos/treino-usuario.txt")!!.readText()
        assertTrue('⁠' in text, "o exemplo precisa ter os caracteres invisíveis do WhatsApp")
        val p = PlanText.parse(text, kb, "Meu treino")
        assertEquals(emptyList(), p.unresolved.map { it.text })
        assertEquals(emptyList(), p.ignored)
        val days = p.draft.days
        // Resumo da semana e o dia de descanso não viram treino; os 4 dias detalhados sim, cada um no seu dia.
        assertEquals(listOf(MONDAY, TUESDAY, THURSDAY, FRIDAY), days.map { it.day })
        assertEquals(
            listOf(
                "Membros Inferiores (Quadríceps e Glúteos)", "Membros Superiores (Peito, Ombros e Tríceps)",
                "Membros Inferiores (Foco Total em Glúteos e Posteriores)", "Membros Superiores (Costas, Bíceps, Ombros e Abdômen)",
            ),
            days.map { it.name },
        )
        assertEquals(listOf(7, 7, 7, 7), days.map { it.items.size })
        // O nome que aparece é o do texto, exatamente.
        fun names(i: Int) = days[i].items.map { it.label ?: kb.exercise(it.exerciseId).name }
        assertEquals(
            listOf(
                "Agachamento (Livre, Smith, Hack ou com Apoio Lombar)", "Leg Press 45º", "Panturrilhas no Leg Press", "Agachamento Búlgaro na máquina",
                "Cadeira Extensora", "Cadeira Adutora", "Panturrilhas em Pé na Máquina",
            ),
            names(0),
        )
        assertEquals(
            listOf(
                "Supino Reto na barra", "Supino Inclinado com Halteres", "Crucifixo na Máquina (Peck Deck)", "Desenvolvimento com Halteres",
                "Elevação Lateral com Halteres", "Tríceps na Polia (com corda)", "Tríceps Coice na Polia",
            ),
            names(1),
        )
        assertEquals("Cadeira Flexora em Pé Unilateral", names(2)[3])
        assertEquals("Prancha Isométria", names(3)[6])
        // E cada um está ligado ao exercício certo do banco.
        assertEquals(
            listOf("barbell_back_squat", "leg_press", "leg_press_calf_raise", "bulgarian_split_squat", "leg_extension", "hip_adduction_machine", "standing_calf_raise_machine"),
            days[0].items.map(::id),
        )
        assertEquals(
            listOf("barbell_bench_press", "incline_dumbbell_press", "pec_deck", "dumbbell_shoulder_press", "dumbbell_lateral_raise", "cable_triceps_pushdown"),
            days[1].items.take(6).map(::id),
        )
        assertEquals("elbow_extension", kb.exercise(days[1].items[6].exerciseId).pattern.value, "tríceps coice é tríceps, não glúteo")
        assertEquals(listOf("barbell_hip_thrust", "lying_or_seated_leg_curl", "cable_glute_kickback", "cable_hip_abduction", "hip_abduction_machine"),
            listOf(0, 2, 4, 5, 6).map { id(days[2].items[it]) })
        assertEquals("hinge", kb.exercise(days[2].items[1].exerciseId).pattern.value, "stiff")
        assertEquals(listOf("seated_cable_row", "straight_arm_pulldown", "dumbbell_reverse_fly", "cable_crunch", "plank"),
            listOf(1, 2, 3, 5, 6).map { id(days[3].items[it]) })
        assertEquals("horizontal_pull", kb.exercise(days[3].items[0].exerciseId).pattern.value)
        assertEquals("elbow_flexion", kb.exercise(days[3].items[4].exerciseId).pattern.value)
        // Palpites (mesmo movimento, nome diferente) ficam marcados para conferir.
        assertTrue((1 to 6) in p.guessed, "tríceps coice é palpite")
        assertFalse((0 to 1) in p.guessed, "leg press tem certeza")
        // Séries e repetições em todas as formas do texto.
        fun sr(d: Int, i: Int) = days[d].items[i].let { "${it.sets}x${it.repsMin}-${it.repsMax}" }
        assertEquals("4x10-12", sr(0, 1))
        assertEquals("4x15-20", sr(0, 2))
        assertEquals("3x10-10", sr(0, 3))
        assertEquals("4x8-8", sr(0, 4), "3 a 4 séries: vale o máximo")
        assertEquals("4x8-10", sr(1, 0))
        assertEquals("4x8-10", sr(2, 0), "\"4 séries. … faça de 8 a 10 repetições\"")
        assertEquals("3x15-15", sr(2, 6), "\"segurando 15 segundos\" é técnica, não exercício em tempo")
        assertNull(days[2].items[6].holdMin)
        val prancha = days[3].items[6]
        assertEquals(3, prancha.sets); assertEquals(45, prancha.holdMin); assertEquals(60, prancha.holdMax)
        // Até a falha → RIR 0; pausa de 10–15 s no meio da série não é o descanso entre séries.
        assertEquals(0, days[1].items[4].rir)
        assertEquals(0, days[3].items[2].rir)
        assertEquals(90, days[2].items[2].restSeconds)
        assertEquals(90, days[2].items[0].restSeconds)
        // Técnicas e recados ficam inteiros na observação.
        assertTrue(days[0].items[4].note!!.contains("depois desce para 60%"))
        assertTrue(days[0].items[0].note!!.startsWith("Se for usar a com apoio lombar"))
        assertTrue(days[3].items[2].note!!.contains("faz isso 2 vezes na mesma série"))
        assertEquals("cada perna", days[0].items[3].note)
        assertEquals("Novo", days[3].items[0].note)
        assertNull(days[0].items[1].note)
        // Cardio é observação do dia, como veio.
        assertEquals(listOf("Cardio 20 minutos esteira", "Cardio 20 minutos escada", "Cardio 20 minutos esteira", "Cardio 20 minutos escada"),
            days.map { it.notes })
        // E o plano inteiro passa para o formato do app sem perder nada.
        val program = Plans.toProgram(p.draft, kb, null)
        assertEquals(0, program.skipped)
        assertEquals("Tríceps Coice na Polia", program.program.sessions[1].exercises[6].exercise.name)
        assertEquals("Cardio 20 minutos esteira", program.program.sessions[0].notes)
    }

    @Test fun `formas comuns de series e repeticoes`() {
        fun sr(line: String) = only(line).let { "${it.sets}x${it.repsMin}-${it.repsMax}" }
        assertEquals("4x10-10", sr("Supino reto 4x10"))
        assertEquals("4x10-12", sr("Supino reto - 4 x 10-12"))
        assertEquals("4x10-10", sr("4x10 Supino reto"))
        assertEquals("3x12-12", sr("Supino reto 3 séries 12 repetições"))
        assertEquals("3x12-12", sr("Supino reto 3 séries de 12"))
        assertEquals("4x6-12", sr("Supino reto 4x12/10/8/6"))
        assertEquals("4x6-12", sr("Supino reto 12-10-8-6"))
        assertEquals("3x8-10", sr("Remada curvada 3 x 8~10"))
        assertEquals("3x8-12", sr("Supino reto"), "só o nome: padrão")
        assertEquals("4x10-10", sr("1) Supino reto 4x10"))
        assertEquals("4x10-10", sr("✅ Supino reto 4×10"))
        assertEquals("4x10-10", sr("*Supino reto* 4x10"))
    }

    @Test fun `descanso rir e falha`() {
        assertEquals(60, only("Supino reto: 3x12 (descanso 60s)").restSeconds)
        assertEquals(90, only("Supino reto 3x12 descanso 1:30").restSeconds)
        assertEquals(120, only("Agachamento livre 5x5 desc 2min").restSeconds)
        assertEquals(1, only("Remada curvada 3x8 rir 1").rir)
        assertEquals(2, only("Rosca direta 3x10 RPE 8").rir)
        val falha = only("Supino reto 3x até a falha")
        assertEquals(3, falha.sets); assertEquals(0, falha.rir); assertEquals("até a falha", falha.note)
        val p = parse("""
            Descanso entre séries: 45s
            Supino reto 3x10
            Crucifixo com halteres 3x12
        """)
        assertEquals(listOf(45, 45), p.draft.days.single().items.map { it.restSeconds })
    }

    @Test fun `exercicio em tempo`() {
        assertEquals(30, only("Prancha 3x30").holdMin)
        assertEquals(60, only("Prancha 3x1min").holdMin)
        assertEquals(40, only("Prancha 3x40s").holdMin)
        // Tempo num exercício contado por repetições fica na observação.
        val wall = only("Agachamento isométrico na parede 3x30s")
        assertNull(wall.holdMin)
        assertTrue(wall.note!!.startsWith("30 s por série"), wall.note)
    }

    @Test fun `nome certo ou palpite do mesmo movimento`() {
        assertEquals("leg_press", id(only("Leg 45 4x12")))
        assertEquals("dumbbell_fly", id(only("Crucifixo 3x12")), "crucifixo não é crucifixo inverso")
        assertEquals("dumbbell_reverse_fly", id(only("Crucifixo inverso 3x15")))
        assertEquals("straight_arm_pulldown", id(only("Pulldown 3x12")))
        assertEquals("lat_pulldown", id(only("Puxada frontal 4x10")))
        assertEquals("cable_glute_kickback", id(only("Glúteo na polia 3x12")))
        val coice = parse("Tríceps coice com halter 3x12")
        assertEquals("elbow_extension", kb.exercise(coice.draft.days.single().items.single().exerciseId).pattern.value)
        assertTrue((0 to 0) in coice.guessed)
        assertEquals("Tríceps coice com halter", coice.draft.days.single().items.single().label)
        // Nome sem pista nenhuma do movimento: a pessoa escolhe.
        val p = parse("Exercício da casa 3x10")
        assertEquals(listOf("Exercício da casa"), p.unresolved.map { it.text })
    }

    @Test fun `cabecalhos de dia em varios formatos`() {
        val p = parse("""
            *TREINO A*
            Supino reto 4x10
            B) Costas
            Puxada frontal 4x10
            Dia 3 - Pernas
            Leg press 4x12
            PEITO E TRÍCEPS
            Supino inclinado 3x10
            Ombros e trapézio
            Desenvolvimento com halteres 3x10
            Quinta: Glúteos
            Elevação pélvica 4x10
            Sábado (Braços)
            Rosca direta 3x10
        """)
        assertEquals(listOf("TREINO A", "B) Costas", "Dia 3 - Pernas", "PEITO E TRÍCEPS", "Ombros e trapézio", "Glúteos", "Braços"), p.draft.days.map { it.name })
        assertEquals(listOf(null, null, null, null, null, THURSDAY, SATURDAY), p.draft.days.map { it.day })
        assertTrue(p.draft.days.all { it.items.size == 1 })
    }

    @Test fun `superserie bi set e tri set`() {
        val a = parse("Bi-set: Rosca direta + Rosca martelo 3x12").draft.days.single().items
        assertEquals(listOf("A", "A"), a.map { it.superset })
        assertEquals(listOf(3, 3), a.map { it.sets })
        val b = parse("""
            Tri-set:
            Supino reto 3x10
            Crucifixo com halteres 3x12
            Flexão de braços 3x15
            Tríceps na polia 3x12
        """).draft.days.single().items
        assertEquals(listOf("A", "A", "A", null), b.map { it.superset })
    }

    @Test fun `observacoes continuacao e cardio`() {
        val p = parse("""
            Segunda: Peito
            Supino reto 4x10
            fazer com pausa de 1 segundo no peito
            Obs: aquecer bem os ombros
            Esteira 15 min
            Sábado: Cardio 40 minutos bike
        """)
        val day = p.draft.days.single()
        assertEquals("fazer com pausa de 1 segundo no peito", day.items.single().note)
        assertEquals("Obs: aquecer bem os ombros\nEsteira 15 min", day.notes)
        // Dia só de cardio não vira treino vazio: fica nas observações do plano.
        assertEquals("Cardio 40 minutos bike", p.draft.notes?.substringAfter(": "))
    }

    @Test fun `cardio do dia vira registro pre preenchido`() {
        assertTrue(PlanText.mentionsCardio("Cardio 20 minutos esteira"))
        assertTrue(PlanText.mentionsCardio("Bike 30 min"))
        assertFalse(PlanText.mentionsCardio("Obs: aquecer bem os ombros"))
        assertEquals("Caminhada" to 20, PlanText.cardioPrefill("Cardio 20 minutos esteira"))
        assertEquals("Bicicleta" to 40, PlanText.cardioPrefill("Cardio 40 minutos bike"))
        assertEquals("Escada" to 15, PlanText.cardioPrefill("Escada 15 a 20 min"))
        assertEquals(null to null, PlanText.cardioPrefill("Cardio leve"))
        assertEquals(listOf("a", "b"), PlanText.noteLines(" a \n\n b"))
    }
}
