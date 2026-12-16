from pathlib import Path
import sqlite3,time,statistics
src=Path('app/src/main/java/com/alananasss/kittytune/data/local/AppDatabase.kt').read_text(encoding="utf-8")
def query(name):return src.split('suspend fun '+name+'(')[0].rsplit('@Query("""',1)[1].split('"""')[0].strip()
old,new=map(query,('getTracksForPlaylistSync','hasDownloadedPlaylistTrack'))
db=sqlite3.connect(':memory:')
db.executescript('CREATE TABLE downloaded_tracks(id INTEGER PRIMARY KEY,localAudioPath TEXT NOT NULL,title TEXT); CREATE TABLE playlist_track_cross_ref(playlistId INTEGER,trackId INTEGER,addedAt INTEGER,PRIMARY KEY(playlistId,trackId));')
for n in (0,1,1000,10000):
 db.execute('DELETE FROM downloaded_tracks')
 db.execute('DELETE FROM playlist_track_cross_ref')
 db.executemany("INSERT INTO downloaded_tracks VALUES (?,'',?)",((i,'x'*200) for i in range(n)))
 db.executemany("INSERT INTO playlist_track_cross_ref VALUES (1,?,?)",((i,n-i) for i in range(n+1)))
 for hit in (-1,0,n-1):
  db.execute("UPDATE downloaded_tracks SET localAudioPath=CASE WHEN id=? THEN 'content://file' ELSE '' END",(hit,))
  for round in range(-2,9):
   for j in range(2):
    k=(round+j)%2
    t=time.perf_counter_ns()
    rows=db.execute((old,new)[k],{'playlistId':1}).fetchall()
    result=bool(rows[0][0]) if k else any(r[1] for r in rows)
    elapsed=time.perf_counter_ns()-t
    assert result==(0<=hit<n)
    print(n,hit,round,k,elapsed,len(rows),sep=',')
