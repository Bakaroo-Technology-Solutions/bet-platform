package com.sunsetbet.modules.settlement;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class SettlementEngineTest {
    private final SettlementEngine.Result finalResult=new SettlementEngine.Result(new BigDecimal("2"),new BigDecimal("1"),new BigDecimal("1"),BigDecimal.ZERO,"OFFICIAL",Instant.now());
    private String resolve(String market,String outcome,BigDecimal line,String period,String event){
        var s=new SettlementEngine.Selection(1,new BigDecimal("2.00"),outcome,market,line,"OPEN","REGULATION_TIME",period,"VOID_IF_ABANDONED_UNLESS_OFFICIAL",event,1);
        return SettlementEngine.resolve(s,finalResult);
    }
    @Test void resolvesFootballWinnerAndCombinationMarkets(){
        assertEquals("WON",resolve("FULL_TIME_RESULT","HOME",null,"FULL_TIME","FINISHED"));
        assertEquals("LOST",resolve("FULL_TIME_RESULT","DRAW",null,"FULL_TIME","FINISHED"));
        assertEquals("WON",resolve("DOUBLE_CHANCE","1X",null,"FULL_TIME","FINISHED"));
        assertEquals("LOST",resolve("DOUBLE_CHANCE","X2",null,"FULL_TIME","FINISHED"));
        assertEquals("WON",resolve("DOUBLE_CHANCE","12",null,"FULL_TIME","FINISHED"));
        assertEquals("LOST",resolve("BOTH_TEAMS_TO_SCORE","NO",null,"FULL_TIME","FINISHED"));
        assertEquals("WON",resolve("BOTH_TEAMS_TO_SCORE","YES",null,"FULL_TIME","FINISHED"));
        assertEquals("WON",resolve("DRAW_NO_BET","HOME",null,"FULL_TIME","FINISHED"));
        var drawSelection=new SettlementEngine.Selection(1,new BigDecimal("2.00"),"HOME","DRAW_NO_BET",null,"OPEN","REGULATION_TIME","FULL_TIME","VOID_IF_ABANDONED_UNLESS_OFFICIAL","FINISHED",1);
        assertEquals("PUSH",SettlementEngine.resolve(drawSelection,new SettlementEngine.Result(BigDecimal.ONE,BigDecimal.ONE,BigDecimal.ONE,BigDecimal.ZERO,"OFFICIAL",Instant.now())));
        assertEquals("WON",resolve("HALF_TIME_RESULT","HOME",null,"FIRST_HALF","FINISHED"));
        assertEquals("LOST",resolve("CORRECT_SCORE","1-1",null,"FULL_TIME","FINISHED"));
        assertEquals("WON",resolve("CORRECT_SCORE","2-1",null,"FULL_TIME","FINISHED"));
    }
    @Test void resolvesTotalsHandicapPushAndHalfResults(){
        assertEquals("WON",resolve("TOTAL_GOALS","OVER",new BigDecimal("2.5"),"FULL_TIME","FINISHED"));
        assertEquals("WON",resolve("TOTAL_GOALS","UNDER",new BigDecimal("3.5"),"FULL_TIME","FINISHED"));
        assertEquals("PUSH",resolve("TOTAL_GOALS","OVER",new BigDecimal("3.0"),"FULL_TIME","FINISHED"));
        assertEquals("HALF_WIN",resolve("TOTAL_GOALS","OVER",new BigDecimal("2.75"),"FULL_TIME","FINISHED"));
        assertEquals("HALF_LOSS",resolve("TOTAL_GOALS","OVER",new BigDecimal("3.25"),"FULL_TIME","FINISHED"));
        assertEquals("WON",resolve("ASIAN_HANDICAP","HOME",new BigDecimal("-0.5"),"FULL_TIME","FINISHED"));
        assertEquals("HALF_LOSS",resolve("ASIAN_HANDICAP","HOME",new BigDecimal("-1.25"),"FULL_TIME","FINISHED"));
        assertEquals("VOID",resolve("FULL_TIME_RESULT","HOME",null,"FULL_TIME","CANCELLED"));
        assertEquals("VOID",resolve("FULL_TIME_RESULT","HOME",null,"FULL_TIME","POSTPONED"));
        assertEquals("WON",resolve("FULL_TIME_RESULT","HOME",null,"FULL_TIME","ABANDONED"));
        assertThrows(RuntimeException.class,()->resolve("FULL_TIME_RESULT","HOME",null,"FULL_TIME","LIVE"));
    }
    @Test void accumulatorPayoutUsesPushAndHalfSettlementFactorsAndRoundsOnce(){
        assertEquals(new BigDecimal("20.00"),SettlementEngine.accumulatorPayout(new BigDecimal("10.00"),java.util.List.of(new BigDecimal("2"),new BigDecimal("2")),java.util.List.of("WON","PUSH")));
        assertEquals(new BigDecimal("15.00"),SettlementEngine.accumulatorPayout(new BigDecimal("10.00"),java.util.List.of(new BigDecimal("2")),java.util.List.of("HALF_WIN")));
        assertEquals(new BigDecimal("5.00"),SettlementEngine.accumulatorPayout(new BigDecimal("10.00"),java.util.List.of(new BigDecimal("2")),java.util.List.of("HALF_LOSS")));
        assertEquals(new BigDecimal("0.00"),SettlementEngine.accumulatorPayout(new BigDecimal("10.00"),java.util.List.of(new BigDecimal("2"),new BigDecimal("3")),java.util.List.of("WON","LOST")));
    }
}
