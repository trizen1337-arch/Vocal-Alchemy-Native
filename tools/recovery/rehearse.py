#!/usr/bin/env python3
"""Disposable-only full repo / SQLite / object recovery rehearsal.

No arguments, credentials, network, Cloudflare calls or production paths.
"""
import hashlib
import json
import shutil
import sqlite3
import subprocess
import tempfile
from pathlib import Path


def git(*args, cwd=None):
    return subprocess.check_output(["git", *map(str, args)], cwd=cwd, text=True, stderr=subprocess.STDOUT).strip()


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def inventory(root):
    result = {}
    for path in sorted(root.rglob("*")):
        if path.is_symlink():
            raise ValueError("symlink in snapshot")
        if path.is_file() and path.relative_to(root).as_posix() != "manifest.json":
            result[path.relative_to(root).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha(path)}
    return result


def refs(repo):
    return git("for-each-ref", "--format=%(refname) %(objectname)", cwd=repo).splitlines()


def snapshot(repo, database, objects, target):
    target.mkdir()
    git("bundle", "create", target / "repo.bundle", "--all", cwd=repo)
    git("bundle", "verify", target / "repo.bundle", cwd=repo)
    with sqlite3.connect(database) as source, sqlite3.connect(target / "db.sqlite") as dest:
        source.backup(dest)
    shutil.copytree(objects, target / "objects")
    (target / "manifest.json").write_text(json.dumps({
        "version": 1, "refs": refs(repo), "head": git("symbolic-ref", "HEAD", cwd=repo),
        "files": inventory(target)
    }, indent=2), encoding="utf-8")


def restore(snapshot_dir, target):
    manifest = json.loads((snapshot_dir / "manifest.json").read_text(encoding="utf-8"))
    if manifest["version"] != 1 or inventory(snapshot_dir) != manifest["files"]:
        raise ValueError("snapshot inventory/checksum mismatch")
    if target.exists():
        raise FileExistsError(target)
    target.mkdir()
    git("clone", "--mirror", snapshot_dir / "repo.bundle", target / "repo.git")
    git("symbolic-ref", "HEAD", manifest["head"], cwd=target / "repo.git")
    git("fsck", "--full", cwd=target / "repo.git")
    assert refs(target / "repo.git") == manifest["refs"]
    shutil.copy2(snapshot_dir / "db.sqlite", target / "db.sqlite")
    shutil.copytree(snapshot_dir / "objects", target / "objects")
    with sqlite3.connect(target / "db.sqlite") as db:
        assert db.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
        assert db.execute("PRAGMA foreign_key_check").fetchall() == []
        rows = db.execute("SELECT key, sha256 FROM media ORDER BY key").fetchall()
        assert rows, "fixture must exercise stored objects"
        for key, digest in rows:
            path = target / "objects" / key
            assert path.is_file() and sha(path) == digest
        return db.execute("SELECT id, handle FROM users ORDER BY id").fetchall(), rows


def main():
    with tempfile.TemporaryDirectory(prefix="dx-recovery-fixture-") as folder:
        root = Path(folder)
        repo = root / "repo"
        repo.mkdir()
        git("init", "-b", "main", cwd=repo)
        git("config", "user.name", "Recovery Fixture", cwd=repo)
        git("config", "user.email", "fixture@example.invalid", cwd=repo)
        (repo / "README.md").write_text("synthetic release\n")
        git("add", ".", cwd=repo)
        git("commit", "-m", "fixture release", cwd=repo)
        git("tag", "fixture-v1", cwd=repo)
        git("checkout", "-b", "feature", cwd=repo)
        (repo / "feature.txt").write_text("synthetic branch\n")
        git("add", ".", cwd=repo)
        git("commit", "-m", "fixture feature", cwd=repo)
        git("checkout", "main", cwd=repo)
        objects = root / "objects"
        (objects / "songs").mkdir(parents=True)
        (objects / "covers").mkdir()
        (objects / "songs" / "a.bin").write_bytes(b"synthetic recording bytes")
        (objects / "covers" / "a.bin").write_bytes(b"synthetic cover bytes")
        database = root / "fixture.sqlite"
        with sqlite3.connect(database) as db:
            db.executescript("""PRAGMA foreign_keys=ON;
                CREATE TABLE users(id INTEGER PRIMARY KEY, handle TEXT UNIQUE);
                CREATE TABLE media(key TEXT PRIMARY KEY, owner INTEGER REFERENCES users(id), sha256 TEXT);
                INSERT INTO users VALUES(1, 'fixture_artist'), (2, 'fixture_listener');""")
            expected_rows = []
            for path in sorted(objects.rglob("*.bin")):
                key = path.relative_to(objects).as_posix()
                digest = sha(path)
                db.execute("INSERT INTO media VALUES (?, 1, ?)", (key, digest))
                expected_rows.append((key, digest))
        original_refs = refs(repo)
        snap = root / "snapshot"
        snapshot(repo, database, objects, snap)
        shutil.rmtree(repo)
        database.unlink()
        shutil.rmtree(objects)
        restored = root / "restored"
        users, rows = restore(snap, restored)
        assert users == [(1, "fixture_artist"), (2, "fixture_listener")]
        assert rows == expected_rows
        assert refs(restored / "repo.git") == original_refs
        assert git("show", "refs/heads/feature:feature.txt", cwd=restored / "repo.git") == "synthetic branch"
        assert git("show", "refs/tags/fixture-v1:README.md", cwd=restored / "repo.git") == "synthetic release"
        print("PASS repo: two branches, release tag, exact refs and git fsck")
        print("PASS database: integrity, foreign keys, exact users and references")
        print("PASS storage: two objects; keys, sizes, SHA-256 and DB references")
        (snap / "objects" / "songs" / "a.bin").write_bytes(b"corrupted")
        rejected = root / "rejected"
        try:
            restore(snap, rejected)
        except ValueError:
            assert not rejected.exists()
            print("PASS corruption: restore rejected before creating destination")
        else:
            raise AssertionError("corruption accepted")
        print("PASS fixture-only rehearsal; no live data accessed")


if __name__ == "__main__":
    main()
