package com.wonday.farm.favorite;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface FavoriteRepository extends JpaRepository<Favorite,Long>{
 Optional<Favorite> findByWorkerIdAndPosting_Id(long workerId,long postingId);
 List<Favorite> findByWorkerIdAndPosting_IdIn(long workerId,Collection<Long> ids);
 long countByWorkerIdAndActiveTrue(long workerId);
 @Query("""
  select f from Favorite f join fetch f.posting
  where f.workerId=:workerId and f.active=true
   and (:beforeId is null or f.favoritedAt<:beforeAt or (f.favoritedAt=:beforeAt and f.id<:beforeId))
  order by f.favoritedAt desc,f.id desc
  """)
 List<Favorite> page(@Param("workerId")long workerId,@Param("beforeAt")LocalDateTime beforeAt,
   @Param("beforeId")Long beforeId,Pageable page);
}
