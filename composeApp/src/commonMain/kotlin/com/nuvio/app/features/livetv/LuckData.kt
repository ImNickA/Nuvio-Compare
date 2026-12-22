package com.nuvio.app.features.livetv

// Race entries from https://api.jolpi.ca/ergast/f1/2026/results/ . Scores are editorial estimates.
internal val entries26 = mapOf(
    "ALB" to ("Alexander Albon" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "ALO" to ("Fernando Alonso" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "ANT" to ("Andrea Kimi Antonelli" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "BEA" to ("Oliver Bearman" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "BOR" to ("Gabriel Bortoleto" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "BOT" to ("Valtteri Bottas" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "CAM" to ("Rafael Camara" to setOf(20,21,22,23)),
    "COL" to ("Franco Colapinto" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "GAS" to ("Pierre Gasly" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "HAD" to ("Isack Hadjar" to setOf(1,2,3,4,5,6,7,8,9,10,11,15,16,17,18,19,20,21,22,23)),
    "HAM" to ("Lewis Hamilton" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "HIR" to ("Ryo Hirakawa" to setOf(19)),
    "HUL" to ("Nico Hülkenberg" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "LAW" to ("Liam Lawson" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "LEC" to ("Charles Leclerc" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "LIN" to ("Arvid Lindblad" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "NOR" to ("Lando Norris" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "OCO" to ("Esteban Ocon" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18)),
    "PER" to ("Sergio Pérez" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "PIA" to ("Oscar Piastri" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "RUS" to ("George Russell" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "SAI" to ("Carlos Sainz" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "STR" to ("Lance Stroll" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
    "TSU" to ("Yuki Tsunoda" to setOf(12,13,14)),
    "VER" to ("Max Verstappen" to setOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23)),
)
internal data class LuckEvent(val round:Int,val session:String,val code:String,val score:Int,val note:String,val url:String)
private const val reports="https://www.formula1.com/en/latest/article/"
internal val incidents26 = buildList<LuckEvent> {
    fun record(r:Int,code:String,points:Int,why:String,url:String,session:String="Race") {
        add(LuckEvent(r,session,code,points,why,url))
    }
    fun collision(r:Int,key:Int,offender:String,victim:String,sprint:Boolean=false) {
        val url="https://api.openf1.org/v1/race_control?session_key=$key"
        val session=if(sprint) "Sprint" else "Race"
        record(r,victim,-3,"Contact with $offender. Stewards penalised $offender for causing the collision.",url,session)
        record(r,offender,0,"Responsible for contact with $victim. Driving errors are neutral.",url,session)
    }
    record(1,"HUL",-10,"Technical failure before the start.",reports+"what-the-teams-said-race-day-in-australia-2026.1uqgmKjDMHI81ZPeEgGNsr")
    val china=reports+"what-the-teams-said-race-day-in-china-2026.6hVXOFx0F2xachN46KTtrL"
    for(code in listOf("NOR","PIA","BOR","ALB"))
        record(2,code,-10,if(code=="NOR") "Electrical failure prevented a start." else "A technical issue prevented a start.",china)
    val canada=reports+"antonelli-wins-dramatic-canadian-grand-prix-as-george-russell-retires-amid-thrilling-mercedes-battle.MzvclJaqCidlYMUXonuDq"
    record(5,"RUS",-8,"Power unit failure while leading.",canada)
    record(5,"PER",-8,"Suspension failure.",canada)
    record(5,"ALO",-8,"Forced out by a seat problem.",canada)
    val positions="https://api.openf1.org/v1/position?session_key=11291"
    record(5,"ANT",3,"Inherited P1 as Russell slowed. Timing at 20:47:39 UTC.",positions)
    record(5,"VER",1,"Inherited P2 as Russell slowed. Timing at 20:47:45 UTC.",positions)
    record(5,"HAM",1,"Inherited P3 as Russell slowed. Timing at 20:47:51 UTC.",positions)
    record(5,"LEC",1,"Inherited P4 as Russell slowed. Timing at 20:47:53 UTC.",positions)
    record(5,"HAD",1,"Inherited P5 as Russell slowed. Timing at 20:47:56 UTC.",positions)
    record(5,"COL",1,"Inherited P6 as Russell slowed. Timing at 20:48:24 UTC.",positions)
    record(5,"LAW",1,"Inherited P7 as Russell slowed. Timing at 20:48:42 UTC.",positions)
    record(6,"VER",-8,"Car cut out on the grid.","https://www.formula1.com/en/video/2026-monaco-grand-prix-onboard-for-verstappen-s-aborted-race-start.1867345417988477554")
    record(14,"STR",-5,"Water pressure issue prevented a time.",reports+"what-the-teams-said-qualifying-in-spain-2026.014qyfNipmqu7dP0ZuCvfc","Qualifying")
    record(14,"BOT",-2,"Impeded by Sainz, who received a grid penalty.","https://www.formula1.com/es-ES/latest/article/sainz-handed-grid-penalty-for-spanish-gp-after-qualifying-infringement.4yL2CwTMI2kOZGXlPZsTtr","Qualifying")
    val baku=reports+"colapinto-hit-with-five-place-grid-penalty-for-bahrain-gp-in-malaysia-after-baku-collision.3gWVfzDMMr5hReiwTt1fPD"
    for(code in listOf("NOR","GAS")) record(15,code,-9,"Taken out in the collision caused by Colapinto.",baku)
    record(15,"COL",0,"Stewards held Colapinto responsible. His own retirement adds no bad luck.",baku)
    collision(2,11240,"ANT","HAD",true)
    collision(2,11245,"OCO","COL")
    collision(5,11291,"PIA","ALB")
    collision(6,11299,"HUL","SAI")
    collision(9,11321,"PER","ALO",true)
    collision(10,11334,"HAM","RUS")
    collision(12,11353,"SAI","ALB")
    collision(16,11731,"BOR","SAI")
    collision(18,11396,"BEA","GAS")
    collision(23,11436,"GAS","LIN")
}

internal data class LuckPoint(val gp:GP,val label:String,val events:List<LuckEvent>,val total:Int)
internal fun luckLine(code:String,through:Int):List<LuckPoint> {
    var score=0
    return grandsPrix.filter { it.season==2026 && it.round<=through }.flatMap { gp ->
        gp.sessions.filterNot { it.first.startsWith("Practice") }.map { (session,_) ->
            val events=incidents26.filter { it.round==gp.round && it.session==session && it.code==code }
            score+=events.sumOf { it.score }
            LuckPoint(gp,session,events,score)
        }
    }
}
