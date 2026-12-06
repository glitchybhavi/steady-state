package core;

import java.util.List;

/**
 * INTERFACE: Repository
 * SYLLABUS TOPIC: Unit 5 - Generic Interface & Type Safety
 * WHAT IS THIS CLASS?: Generic CRUD repository contract for domain entities.
 */
public interface Repository<T> {
    void save(T item);

    T findById(String id);

    List<T> findAll();

    boolean deleteById(String id);
}
