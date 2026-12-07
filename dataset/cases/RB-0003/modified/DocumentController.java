package com.acme.docs.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {
    private final DocumentService documents;

    public DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    @GetMapping("/{id}")
    public ResponseEntity<DocumentDto> get(@PathVariable long id, Authentication auth) {
        Document doc = documents.find(id);
        if (doc == null) {
            return ResponseEntity.notFound().build();
        }
        if (!doc.getOwner().equals(auth.getName())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(DocumentDto.from(doc));
    }

    @PutMapping("/{id}/title")
    public ResponseEntity<DocumentDto> rename(@PathVariable long id, @RequestBody RenameRequest req) {
        Document doc = documents.find(id);
        if (doc == null) {
            return ResponseEntity.notFound().build();
        }
        doc.setTitle(req.title());
        documents.save(doc);
        return ResponseEntity.ok(DocumentDto.from(doc));
    }
}
