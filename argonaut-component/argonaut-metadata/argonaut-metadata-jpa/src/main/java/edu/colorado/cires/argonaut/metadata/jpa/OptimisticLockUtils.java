package edu.colorado.cires.argonaut.metadata.jpa;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.OptimisticLockException;
import java.util.function.Consumer;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class OptimisticLockUtils {

  private static final Logger LOGGER = LoggerFactory.getLogger(OptimisticLockUtils.class);


  private OptimisticLockUtils() {

  }

  static void handleOptimisticLockException(int maxOptimisticLockRetries, EntityManagerFactory entityManagerFactory, Consumer<EntityManager> doer) {
    Exception caught = null;
    for (int i = 0; i <= maxOptimisticLockRetries; i++) {
      caught = null;
      try (EntityManager em = entityManagerFactory.createEntityManager()) {
        EntityTransaction tx = em.getTransaction();
        tx.begin();
        try {
          doer.accept(em);
          tx.commit();
          break;
        } catch (OptimisticLockException e) {
          caught = e;
          LOGGER.info("Concurrent update detected. Retry may be executed. Retry count: {}", i, e);
          tx.rollback();
        } catch (Exception e) {
          caught = e;
          tx.rollback();
          if(ExceptionUtils.indexOfType(e, OptimisticLockException.class) == -1) {
            throw e;
          }
          LOGGER.info("Concurrent update detected. Retry may be executed. Retry count: {}", i, e);
        }
      }
    }
    if (caught != null) {
      throw new RuntimeException("Concurrent updates unable to be resolved after " + maxOptimisticLockRetries + " retries. ", caught);
    }
  }

}
