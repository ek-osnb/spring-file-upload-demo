package ek.osnb.demo.fileuploaddemo.images;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface ImageMetadataRepository extends JpaRepository<ImageMetadata, UUID> {

    List<ImageMetadata> findAllByOrderByCreatedAtDesc();
}
