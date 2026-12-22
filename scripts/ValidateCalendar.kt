package com.nuvio.app.features.livetv
fun main() {
    check(grandsPrix.size==47)
    check(grandsPrix.zipWithNext().all { (a,b) -> a.start<b.start })
    for (gp in grandsPrix) {
        val circuit=circuits.getValue(gp.track)
        check(circuit.coordinates.split(" ").size>=12)
        check(circuit.metres in 2500..8000)
        check(gp.sessions.size==5 && gp.sessions.last().first=="Race")
        check(gp.sessions.zipWithNext().all { (a,b) -> a.second<b.second })
        if(gp.season==2026) check(archive2026.containsKey(gp.round to "Race"))
    }
    check(archive2026.values.all { it.matches(Regex("[a-z0-9-]+")) })
    println("47 weekends, 235 ordered sessions, "+circuits.size+" circuits, "+archive2026.size+" archive shortcuts")
}
private val verifyLuck=run {
    check(entries26.size==25)
    for(e in incidents26) {
        check(e.round in entries26.getValue(e.code).second)
        check(luckLine(e.code,e.round).any { e in it.events })
    }
    check(luckLine("NOR",14).none { it.gp.round>=15 })
    for((c,score) in mapOf("NOR" to -9,"COL" to 0,"GAS" to -9)) {
        val line=luckLine(c,15)
        check(line.last().total-line[line.lastIndex-1].total==score)
        check(line.last().events.size==1)
    }
    check(luckLine("NOR",2).last().total == -10)
    check(luckLine("ANT",5).last().total == 3)
    check(luckLine("STR",14).dropLast(1).last().total == -5)
    println("Verified "+incidents26.size+" incident entries and spoiler cutoff")
}
