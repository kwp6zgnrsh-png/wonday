package com.wonday.farm.favorite;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
public interface FavoriteReceiptRepository extends JpaRepository<FavoriteReceipt,Long>{
 Optional<FavoriteReceipt> findByWorkerIdAndRequestKey(long workerId,String requestKey);
}
