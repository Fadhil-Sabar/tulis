#!/usr/bin/env python3
import csv
import io
import math
import sys


def frame_durations(stream):
	rows = list(csv.reader(stream))
	header_index = next((i for i, row in enumerate(rows) if row and row[0].strip() == "Flags"), None)
	if header_index is None:
		raise ValueError("Header framestats tidak ditemukan")
	header = [field.strip() for field in rows[header_index]]
	try:
		start_index = header.index("IntendedVsync")
		end_index = header.index("FrameCompleted")
	except ValueError as error:
		raise ValueError(f"Kolom framestats tidak ditemukan: {error}") from error

	durations = []
	for row in rows[header_index + 1:]:
		if len(row) <= max(start_index, end_index) or not row[0].strip().isdigit():
			continue
		try:
			flags = int(row[0])
			start = int(row[start_index])
			end = int(row[end_index])
		except ValueError:
			continue
		if flags == 0 and start > 0 and end >= start and end < 9_223_372_036_854_775_807:
			durations.append((end - start) / 1_000_000)
	if not durations:
		raise ValueError("Tidak ada frame valid. Pastikan editor aktif selama skenario.")
	return durations


def self_test():
	header = "Flags,IntendedVsync,FrameCompleted,Extra\n"
	rows = "".join(f"0,{i * 1_000_000},{i * 1_000_000 + i * 1_000_000},x\n" for i in range(1, 21))
	rows += "1,21000000,22000000,x\n"
	rows += "0,23000000,9223372036854775807,x\n"
	durations = frame_durations(io.StringIO("Profile data in ms:\n" + header + rows))
	assert len(durations) == 20
	assert max(durations) == 20
	assert sorted(durations)[math.ceil(len(durations) * 0.95) - 1] == 19
	print("Parser framestats lulus self-test sintetis.")


def main():
	if len(sys.argv) == 2 and sys.argv[1] == "--self-test":
		self_test()
		return
	if len(sys.argv) != 2:
		raise SystemExit(f"Pemakaian: {sys.argv[0]} FRAMESTATS_FILE | --self-test")
	try:
		with open(sys.argv[1], newline="", encoding="utf-8", errors="replace") as source:
			durations = frame_durations(source)
	except (OSError, ValueError) as error:
		raise SystemExit(str(error)) from error
	durations.sort()
	p95 = durations[max(0, math.ceil(len(durations) * 0.95) - 1)]
	print(f"Frame valid: {len(durations)}")
	print(f"Durasi frame p95: {p95:.2f} ms")
	print(f"Frame > 16.7 ms: {sum(duration > 16.7 for duration in durations)}")
	print(f"Frame > 33.3 ms: {sum(duration > 33.3 for duration in durations)}")


if __name__ == "__main__":
	main()
