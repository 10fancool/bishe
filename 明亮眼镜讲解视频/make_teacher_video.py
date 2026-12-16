from pathlib import Path
import json
import re
import subprocess
import sys

sys.path.insert(0, r'C:\Users\fancool\Desktop\毕设\.tools\video-python')
import imageio_ffmpeg

WORK = Path(__file__).resolve().parent
RAW = WORK / 'raw-teacher'
FFMPEG = imageio_ffmpeg.get_ffmpeg_exe()
OUTPUT = WORK / '明亮视光项目讲解_教师版_无声字幕.mp4'
ASS = WORK / 'teacher-captions.ass'
SRT = WORK / '明亮视光项目讲解_教师版_字幕.srt'
CONCAT = WORK / 'segments-teacher.txt'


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
    milliseconds = int(round(max(0, value) * 1000))
    hours, milliseconds = divmod(milliseconds, 3600000)
    minutes, milliseconds = divmod(milliseconds, 60000)
    seconds, milliseconds = divmod(milliseconds, 1000)
    return f'{hours:02d}:{minutes:02d}:{seconds:02d},{milliseconds:03d}'


timeline = json.loads((WORK / 'teacher-timeline.json').read_text(encoding='utf-8'))
segments = []
offset = 0.0
for segment in timeline['segments']:
    file = RAW / segment['file']
    duration = probe_duration(file)
    segments.append((segment, duration, offset))
    offset += duration

CONCAT.write_text(''.join(f"file 'raw-teacher/{segment['file']}'\n" for segment, _, _ in segments), encoding='utf-8')

ass_header = '''[Script Info]
Title: 明亮视光项目讲解（教师版）
ScriptType: v4.00+
PlayResX: 1920
PlayResY: 1080
WrapStyle: 0
ScaledBorderAndShadow: yes

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Caption,Microsoft YaHei,30,&H00FFFFFF,&H000000FF,&H00000000,&H78000000,-1,0,0,0,100,100,0,0,3,6,0,2,80,80,38,1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
'''

events = []
srt_entries = []
index = 1
for segment, duration, segment_offset in segments:
    for mark in segment['marks']:
        captions = mark['captions']
        page_start = segment_offset + mark['start']
        page_end = min(segment_offset + mark['end'], segment_offset + duration - 0.05)
        weights = [max(1, len(re.sub(r'[\s，。；、]', '', text))) for text in captions]
        total_weight = sum(weights)
        cursor = page_start
        for caption_index, (caption, weight) in enumerate(zip(captions, weights)):
            if caption_index == len(captions) - 1:
                end = page_end
            else:
                end = cursor + (page_end - page_start) * weight / total_weight
            events.append(f'Dialogue: 0,{ass_time(cursor)},{ass_time(end)},Caption,,0,0,0,,{caption}')
            srt_entries.append(f'{index}\n{srt_time(cursor)} --> {srt_time(end)}\n{caption}\n')
            index += 1
            cursor = end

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
(WORK / 'encode-teacher.log').write_text(log, encoding='utf-8')
if result.returncode != 0 or not OUTPUT.exists():
    raise RuntimeError(f'视频合成失败：\n{log[-12000:]}')

print(json.dumps({
    'output': str(OUTPUT),
    'duration': offset,
    'captions': len(srt_entries),
    'srt': str(SRT)
}, ensure_ascii=False, indent=2))
