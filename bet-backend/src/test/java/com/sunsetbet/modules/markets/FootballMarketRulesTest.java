package com.sunsetbet.modules.markets;

import static com.sunsetbet.modules.markets.FootballMarketRules.*;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class FootballMarketRulesTest {
    @Test void acceptsAllSupportedMarketShapes(){
        assertThatCode(()->validate(Type.FULL_TIME_RESULT,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("HOME","DRAW","AWAY"))).doesNotThrowAnyException();
        assertThatCode(()->validate(Type.DOUBLE_CHANCE,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("1X","12","X2"))).doesNotThrowAnyException();
        assertThatCode(()->validate(Type.BOTH_TEAMS_TO_SCORE,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("YES","NO"))).doesNotThrowAnyException();
        assertThatCode(()->validate(Type.TOTAL_GOALS,new BigDecimal("2.5"),Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("OVER","UNDER"))).doesNotThrowAnyException();
        assertThatCode(()->validate(Type.DRAW_NO_BET,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("HOME","AWAY"))).doesNotThrowAnyException();
        assertThatCode(()->validate(Type.HALF_TIME_RESULT,null,Period.FIRST_HALF,ScoringScope.REGULATION_TIME,List.of("HOME","DRAW","AWAY"))).doesNotThrowAnyException();
        assertThatCode(()->validate(Type.ASIAN_HANDICAP,new BigDecimal("-0.25"),Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("HOME","AWAY"))).doesNotThrowAnyException();
        assertThatCode(()->validate(Type.CORRECT_SCORE,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("0-0","1-0","0-1"))).doesNotThrowAnyException();
    }

    @Test void rejectsWrongOutcomesLinesAndPeriods(){
        assertThatThrownBy(()->validate(Type.FULL_TIME_RESULT,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("HOME","AWAY"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->validate(Type.DOUBLE_CHANCE,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("1X","1X","X2"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->validate(Type.TOTAL_GOALS,new BigDecimal("2.25"),Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("OVER","UNDER"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->validate(Type.ASIAN_HANDICAP,new BigDecimal("0.30"),Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("HOME","AWAY"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->validate(Type.HALF_TIME_RESULT,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("HOME","DRAW","AWAY"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->validate(Type.CORRECT_SCORE,null,Period.FULL_TIME,ScoringScope.REGULATION_TIME,List.of("HOME","AWAY"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void terminalStatesCannotReopen(){
        assertThatCode(()->validateTransition(Status.OPEN,Status.SUSPENDED)).doesNotThrowAnyException();
        assertThatCode(()->validateTransition(Status.SUSPENDED,Status.OPEN)).doesNotThrowAnyException();
        assertThatThrownBy(()->validateTransition(Status.SETTLED,Status.OPEN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->validateTransition(Status.VOIDED,Status.CLOSED)).isInstanceOf(IllegalArgumentException.class);
    }
}
