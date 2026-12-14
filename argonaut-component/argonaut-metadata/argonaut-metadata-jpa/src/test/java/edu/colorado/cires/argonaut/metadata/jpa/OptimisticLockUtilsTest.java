package edu.colorado.cires.argonaut.metadata.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.OptimisticLockException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

public class OptimisticLockUtilsTest {

  @Test
  public void testHandleOptimisticLockException() {
    int maxOptimisticLockRetries = 2;
    EntityManagerFactory entityManagerFactory = mock(EntityManagerFactory.class);

    EntityManager entityManager = mock(EntityManager.class);
    when(entityManagerFactory.createEntityManager()).thenReturn(entityManager);
    EntityTransaction tx = mock(EntityTransaction.class);
    when(entityManager.getTransaction()).thenReturn(tx);

    AtomicInteger counter = new AtomicInteger();
    Consumer<EntityManager> doer = (em) -> {
      int i = counter.incrementAndGet();
      if (i == 1) {
        throw new OptimisticLockException("try again");
      }
    };
    OptimisticLockUtils.handleOptimisticLockException(maxOptimisticLockRetries, entityManagerFactory, doer);
    assertEquals(2, counter.get());
    verify(tx, times(1)).rollback();
    verify(tx, times(1)).commit();
  }


  @Test
  public void testHandleOptimisticLockExceptionNested() {
    int maxOptimisticLockRetries = 2;
    EntityManagerFactory entityManagerFactory = mock(EntityManagerFactory.class);

    EntityManager entityManager = mock(EntityManager.class);
    when(entityManagerFactory.createEntityManager()).thenReturn(entityManager);
    EntityTransaction tx = mock(EntityTransaction.class);
    when(entityManager.getTransaction()).thenReturn(tx);

    AtomicInteger counter = new AtomicInteger();
    Consumer<EntityManager> doer = (em) -> {
      int i = counter.incrementAndGet();
      if (i == 1) {
        throw new RuntimeException("try again parent", new OptimisticLockException("try again"));
      }
    };
    OptimisticLockUtils.handleOptimisticLockException(maxOptimisticLockRetries, entityManagerFactory, doer);
    assertEquals(2, counter.get());
    verify(tx, times(1)).rollback();
    verify(tx, times(1)).commit();
  }

  @Test
  public void testHandleOptimisticLockExceptionGiveUp() {
    int maxOptimisticLockRetries = 2;
    EntityManagerFactory entityManagerFactory = mock(EntityManagerFactory.class);

    EntityManager entityManager = mock(EntityManager.class);
    when(entityManagerFactory.createEntityManager()).thenReturn(entityManager);
    EntityTransaction tx = mock(EntityTransaction.class);
    when(entityManager.getTransaction()).thenReturn(tx);

    Consumer<EntityManager> doer = (em) -> {
        throw new RuntimeException("try again parent", new OptimisticLockException("try again"));
    };
    assertThrows(RuntimeException.class, () -> OptimisticLockUtils.handleOptimisticLockException(maxOptimisticLockRetries, entityManagerFactory, doer));
    verify(tx, times(3)).rollback();
    verify(tx, times(0)).commit();
  }


  @Test
  public void testHandleOptimisticLockExceptionSuccess() {
    int maxOptimisticLockRetries = 2;
    EntityManagerFactory entityManagerFactory = mock(EntityManagerFactory.class);

    EntityManager entityManager = mock(EntityManager.class);
    when(entityManagerFactory.createEntityManager()).thenReturn(entityManager);
    EntityTransaction tx = mock(EntityTransaction.class);
    when(entityManager.getTransaction()).thenReturn(tx);

    AtomicInteger counter = new AtomicInteger();
    Consumer<EntityManager> doer = (em) -> {
      counter.incrementAndGet();
    };
    OptimisticLockUtils.handleOptimisticLockException(maxOptimisticLockRetries, entityManagerFactory, doer);
    assertEquals(1, counter.get());
    verify(tx, times(0)).rollback();
    verify(tx, times(1)).commit();
  }


  @Test
  public void testHandleOptimisticLockExceptionError() {
    int maxOptimisticLockRetries = 2;
    EntityManagerFactory entityManagerFactory = mock(EntityManagerFactory.class);

    EntityManager entityManager = mock(EntityManager.class);
    when(entityManagerFactory.createEntityManager()).thenReturn(entityManager);
    EntityTransaction tx = mock(EntityTransaction.class);
    when(entityManager.getTransaction()).thenReturn(tx);

    AtomicInteger counter = new AtomicInteger();
    Consumer<EntityManager> doer = (em) -> {
      counter.incrementAndGet();
      throw new RuntimeException("test");
    };
    assertThrows(RuntimeException.class, () -> OptimisticLockUtils.handleOptimisticLockException(maxOptimisticLockRetries, entityManagerFactory, doer));
    assertEquals(1, counter.get());
    verify(tx, times(1)).rollback();
    verify(tx, times(0)).commit();
  }


}