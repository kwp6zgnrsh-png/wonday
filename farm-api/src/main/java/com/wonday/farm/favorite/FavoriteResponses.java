package com.wonday.farm.favorite;
import java.time.*;
import java.math.BigDecimal;
import java.util.List;
public final class FavoriteResponses {
 private FavoriteResponses(){}
 public record State(long jobPostingId,boolean available,boolean favorite,long version,Instant favoritedAt,Instant updatedAt){}
 public record Count(long totalCount){}
 public record States(List<State> items){}
 public record Posting(long jobPostingId,String title,String workLocation,String cropCode,String cropName,
   String workTypeCode,String workTypeName,String workGroupId,int headcount,long dailyWage,
   BigDecimal latitude,BigDecimal longitude,String recruitmentStatus,List<LocalDate> workDates,List<LocalDate> recruitingWorkDates){}
 public record Item(State state,Posting posting){}
 public record Page(List<Item> items,String nextCursor,boolean hasMore){}
}
