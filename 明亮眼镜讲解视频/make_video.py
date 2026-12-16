from pathlib import Path
import json
import re
import subprocess
import sys

sys.path.insert(0, r'C:\Users\fancool\Desktop\毕设\.tools\video-python')
import imageio_ffmpeg

WORK = Path(__file__).resolve().parent
RAW = WORK / 'raw'
FFMPEG = imageio_ffmpeg.get_ffmpeg_exe()
OUTPUT = WORK / '明亮视光项目讲解_无声字幕版.mp4'
ASS = WORK / 'project-captions.ass'
SRT = WORK / '明亮视光项目讲解_字幕.srt'
CONCAT = WORK / 'segments.txt'


def probe_duration(file: Path) -> float:
    result = subprocess.run([FFMPEG, '-hide_banner', '-i', str(file)], capture_output=True)
    text = result.stderr.decode('utf-8', errors='replace')
    match = re.search(r'Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)', text)
    if not match:
        raise RuntimeError(f'无法读取视频时长：{file}\n{text}')
    hours, minutes, seconds = match.groups()
    return int(hours) * 3600 + int(minutes) * 60 + float(seconds)


def ass_time(value: float) -> str:
    value = max(0, value)
    hours = int(value // 3600)
    minutes = int((value % 3600) // 60)
    seconds = value % 60
    return f'{hours}:{minutes:02d}:{seconds:05.2f}'


def srt_time(value: float) -> str:
    value = max(0, value)
    milliseconds = int(round(value * 1000))
    hours, milliseconds = divmod(milliseconds, 3600000)
    minutes, milliseconds = divmod(milliseconds, 60000)
    seconds, milliseconds = divmod(milliseconds, 1000)
    return f'{hours:02d}:{minutes:02d}:{seconds:02d},{milliseconds:03d}'


def ass_escape(text: str) -> str:
    return text.replace('{', '（').replace('}', '）')


timeline = json.loads((WORK / 'recording-timeline.json').read_text(encoding='utf-8'))
segments = []
offset = 0.0
for segment in timeline['segments']:
    file = RAW / segment['file']
    duration = probe_duration(file)
    segments.append((segment, duration, offset))
    offset += duration

CONCAT.write_text(''.join(f"file 'raw/{segment['file']}'\n" for segment, _, _ in segments), encoding='utf-8')

ass_header = '''[Script Info]
Title: 明亮视光项目讲解
ScriptType: v4.00+
PlayResX: 1920
PlayResY: 1080
WrapStyle: 0
ScaledBorderAndShadow: yes

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Caption,Microsoft YaHei,30,&H00FFFFFF,&H000000FF,&H00000000,&H78000000,-1,0,0,0,100,100,0,0,3,6,0,2,70,70,38,1
Style: Chapter,Microsoft YaHei,24,&H00783C1E,&H000000FF,&H00FFFFFF,&H10FFFFFF,-1,0,0,0,100,100,0,0,3,5,0,9,40,40,30,1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
'''

events = []
srt_entries = []
index = 1
for segment, duration, segment_offset in segments:
    for mark in segment['marks']:
        start = segment_offset + mark['start']
        end = min(segment_offset + mark['end'], segment_offset + duration - 0.05)
        caption = mark['caption'].replace('系统N项目', '系统\\N项目')
        chapter = mark['chapter']
        events.append(f"Dialogue: 0,{ass_time(start)},{ass_time(end)},Caption,,0,0,0,,{ass_escape(caption)}")
        events.append(f"Dialogue: 1,{ass_time(start)},{ass_time(end)},Chapter,,0,0,0,,{ass_escape(chapter)}")
        srt_entries.append(f"{index}\n{srt_time(start)} --> {srt_time(end)}\n{caption.replace(chr(92) + 'N', chr(10))}\n")
        index += 1

ASS.write_text(ass_header + '\n'.join(events) + '\n', encoding='utf-8-sig')
SRT.write_text('\n'.join(srt_entries), encoding='utf-8-sig')

command = [
    FFMPEG, '-y', '-hide_banner',
    '-f', 'concat', '-safe', '0', '-i', CONCAT.name,
    '-vf', f'scale=1920:1080:flags=lanczos,subtitles={ASS.name}',
    '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '20',
    '-pix_fmt', 'yuv420p', '-r', '30', '-movflags', '+faststart',
    '-an', str(OUTPUT)
]
result = subprocess.run(command, cwd=WORK, capture_output=True)
log = (result.stdout + result.stderr).decode('utf-8', errors='replace')
(WORK / 'encode.log').write_text(log, encoding='utf-8')
if result.returncode != 0 or not OUTPUT.exists():
    raise RuntimeError(f'视频合成失败：\n{log[-12000:]}')

print(json.dumps({
    'output': str(OUTPUT),
    'duration': offset,
    'captions': len(srt_entries),
    'srt': str(SRT)
}, ensure_ascii=False, indent=2))
