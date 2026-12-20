package com.sunsetbet.modules.markets;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class FootballMarketRules {
    private static final Pattern SCORE=Pattern.compile("(?:[0-9]|[1-9][0-9])-(?:[0-9]|[1-9][0-9])");
    private FootballMarketRules(){}

    public enum Type { FULL_TIME_RESULT, DOUBLE_CHANCE, BOTH_TEAMS_TO_SCORE, TOTAL_GOALS, DRAW_NO_BET, HALF_TIME_RESULT, ASIAN_HANDICAP, CORRECT_SCORE }
    public enum Period { FULL_TIME, FIRST_HALF }
    public enum ScoringScope { REGULATION_TIME, INCLUDING_EXTRA_TIME }
    public enum CancellationRule { VOID_IF_CANCELLED, VOID_IF_ABANDONED_UNLESS_OFFICIAL, VOID_IF_NOT_STARTED }
    public enum Status { OPEN, SUSPENDED, CLOSED, SETTLED, VOIDED }

    public static void validate(Type type, BigDecimal line, Period period, ScoringScope scope, List<String> outcomes) {
        if(type==null||period==null||scope==null)throw new IllegalArgumentException("Market type, period, and scoring scope are required");
        if(type==Type.HALF_TIME_RESULT && period!=Period.FIRST_HALF)throw new IllegalArgumentException("Half-time result must use FIRST_HALF");
        if(type!=Type.HALF_TIME_RESULT && period!=Period.FULL_TIME)throw new IllegalArgumentException("This football market must use FULL_TIME");
        if(type==Type.HALF_TIME_RESULT && scope!=ScoringScope.REGULATION_TIME)throw new IllegalArgumentException("Half-time result uses regulation time");
        if((type==Type.TOTAL_GOALS||type==Type.ASIAN_HANDICAP)!=(line!=null))throw new IllegalArgumentException("Only total-goals and Asian-handicap markets require a line");
        if(line!=null){
            if(line.abs().compareTo(new BigDecimal("30"))>0||line.scale()>3)throw new IllegalArgumentException("Market line is outside supported precision or range");
            if(type==Type.TOTAL_GOALS && line.remainder(new BigDecimal("0.5")).compareTo(BigDecimal.ZERO)!=0)throw new IllegalArgumentException("Total-goals lines must use half-goal increments");
            if(type==Type.ASIAN_HANDICAP && line.multiply(new BigDecimal("4")).remainder(BigDecimal.ONE).compareTo(BigDecimal.ZERO)!=0)throw new IllegalArgumentException("Asian handicap lines must use quarter-goal increments");
        }
        if(outcomes==null)throw new IllegalArgumentException("Outcomes are required");
        List<String> normalized=outcomes.stream().map(s->s==null?"":s.trim().toUpperCase(Locale.ROOT)).toList();
        if(normalized.stream().anyMatch(String::isBlank)||new HashSet<>(normalized).size()!=normalized.size())throw new IllegalArgumentException("Outcomes must be non-empty and unique");
        Set<String> actual=new HashSet<>(normalized);
        Set<String> expected=switch(type){
            case FULL_TIME_RESULT,HALF_TIME_RESULT -> Set.of("HOME","DRAW","AWAY");
            case DOUBLE_CHANCE -> Set.of("1X","12","X2");
            case BOTH_TEAMS_TO_SCORE -> Set.of("YES","NO");
            case TOTAL_GOALS -> Set.of("OVER","UNDER");
            case DRAW_NO_BET,ASIAN_HANDICAP -> Set.of("HOME","AWAY");
            case CORRECT_SCORE -> null;
        };
        if(expected!=null&&!actual.equals(expected))throw new IllegalArgumentException("Outcomes do not match the market type");
        if(type==Type.CORRECT_SCORE && (actual.size()<2||actual.stream().anyMatch(score->!SCORE.matcher(score).matches())))throw new IllegalArgumentException("Correct-score market requires at least two valid home-away score outcomes");
    }

    public static void validateTransition(Status from,Status to){
        if(from==to)return;
        boolean allowed=switch(from){
            case OPEN -> Set.of(Status.SUSPENDED,Status.CLOSED,Status.SETTLED,Status.VOIDED).contains(to);
            case SUSPENDED -> Set.of(Status.OPEN,Status.CLOSED,Status.SETTLED,Status.VOIDED).contains(to);
            case CLOSED -> Set.of(Status.OPEN,Status.SUSPENDED,Status.SETTLED,Status.VOIDED).contains(to);
            case SETTLED,VOIDED -> false;
        };
        if(!allowed)throw new IllegalArgumentException("Invalid market lifecycle transition: "+from+" -> "+to);
    }
}
