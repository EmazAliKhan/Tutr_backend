package com.tutr.backend.service;

import com.tutr.backend.model.entity.StudentReport;
import com.tutr.backend.model.entity.TutorReport;
import com.tutr.backend.repository.StudentReportRepository;
import com.tutr.backend.repository.TutorReportRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrphanEvidenceCleanupScheduler {

    private final TutorReportRepository tutorReportRepository;
    private final StudentReportRepository studentReportRepository;

    private static final String EVIDENCE_FOLDER = "uploads/report-evidence";

    /**
     * A file must be at least this old before it becomes eligible for deletion.
     * Protects users who are still filling in a report form.
     */
    private static final int GRACE_MINUTES = 30;

    /**
     * The job runs every 30 minutes. Combined with GRACE_MINUTES = 30,
     * an orphan file is deleted between 30 and 60 minutes after upload.
     */
    @Scheduled(fixedDelay = 1800000)
    @Transactional
    public void deleteOrphanEvidence() {
        try {
            File folder = new File(EVIDENCE_FOLDER);
            if (!folder.exists() || !folder.isDirectory()) {
                log.debug("Evidence folder does not exist — skipping cleanup");
                return;
            }

            // 1. Collect every evidence URL still referenced by a live report
            Set<String> referencedUrls = new HashSet<>();

            for (TutorReport r : tutorReportRepository.findAll()) {
                if (r.getEvidenceUrls() != null) {
                    referencedUrls.addAll(r.getEvidenceUrls());
                }
            }
            for (StudentReport r : studentReportRepository.findAll()) {
                if (r.getEvidenceUrls() != null) {
                    referencedUrls.addAll(r.getEvidenceUrls());
                }
            }

            log.debug("Orphan cleanup — {} referenced URLs in DB", referencedUrls.size());

            // 2. Scan the folder
            File[] files = folder.listFiles();
            if (files == null) return;

            LocalDateTime cutoff = LocalDateTime.now().minusMinutes(GRACE_MINUTES);
            int kept = 0, deleted = 0, skippedRecent = 0;

            for (File f : files) {
                String url = "/uploads/report-evidence/" + f.getName();

                // Skip — the file is still referenced by a report
                if (referencedUrls.contains(url)) {
                    kept++;
                    continue;
                }

                // Skip — the file is younger than the grace period
                LocalDateTime lastModified = LocalDateTime.ofInstant(
                        Instant.ofEpochMilli(f.lastModified()),
                        ZoneId.systemDefault());
                if (lastModified.isAfter(cutoff)) {
                    skippedRecent++;
                    continue;
                }

                // Delete the orphan
                if (f.delete()) {
                    deleted++;
                    log.debug("Deleted orphan evidence: {}", f.getName());
                } else {
                    log.warn("Failed to delete orphan evidence: {}", f.getName());
                }
            }

            if (deleted > 0 || kept > 0) {
                log.info("Orphan evidence cleanup — deleted={}, kept={}, skippedRecent={}",
                        deleted, kept, skippedRecent);
            }
        } catch (Exception e) {
            log.warn("Orphan evidence cleanup failed: {}", e.getMessage());
        }
    }
}