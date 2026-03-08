# Minecraft Server — Kotlin + Java 21

## 프로젝트 개요
Minecraft Java Edition 1.21.11 (protocol 774) 호환 서버를 Kotlin + Java 21 기반으로 구현.
Minestom과 유사한 방식으로 멀티스레드를 설계 단계부터 반영.

## 기술 스택
- **언어**: Kotlin (JVM), Java 21 interop
- **동시성**: Kotlin Coroutine + Java 21 Virtual Thread
- **네트워크**: Netty
- **빌드**: Gradle 8.12 (Kotlin DSL)
- **JDK**: Eclipse Adoptium 21.0.10 (`C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot`)
- **타겟 MC 버전**: 1.21.11 (protocol 774)

## 패키지 구조
```
src/main/kotlin/dev/enbraining/minecraft/
├── Main.kt                          # 엔트리포인트 + ServerDispatchers
├── network/
│   ├── NettyServer.kt               # Netty TCP 서버 (port 25565)
│   ├── MinecraftFrameDecoder.kt     # VarInt 프레임 디코더
│   ├── MinecraftFramePrepender.kt   # VarInt 프레임 인코더
│   ├── VarIntUtil.kt                # VarInt/String 유틸리티
│   ├── PacketDecoder.kt             # RawPacket 추출
│   ├── PacketEncoder.kt             # OutboundPacket 인코딩
│   ├── PacketHandler.kt             # 프로토콜 상태머신
│   └── PlayerConnection.kt          # 연결 래퍼
├── world/
│   ├── Region.kt
│   ├── Chunk.kt
│   ├── generator/WorldGenerator.kt
│   └── storage/AnvilStorage.kt
├── tick/
│   ├── TickLoop.kt
│   └── TickDispatcher.kt
├── entity/
│   ├── Entity.kt
│   └── ai/EntityAI.kt
└── api/
    ├── Plugin.kt
    ├── event/EventBus.kt
    └── scheduler/CoroutineScheduler.kt
```

## 구현 진행 상황

### Phase 1 — 네트워크 & 핸드셰이크 ✅ 완료
- [x] Netty 기반 TCP 서버 구동
- [x] VarInt 프레임 코덱 (Decoder/Prepender)
- [x] PacketDecoder/Encoder (RawPacket, OutboundPacket)
- [x] 프로토콜 상태머신 (HANDSHAKE → STATUS/LOGIN → PLAY)
- [x] 서버 목록 핑 응답 (version, players, description)
- [x] Login Start → Login Success
- [x] 빌드 성공 확인

### Phase 2 — 월드 & 청크 ✅ 완료 (코드 구현)
- [x] PacketHandler를 1.21.11 (protocol 774) 기준으로 업데이트
- [x] Configuration 상태 추가 (LOGIN → CONFIGURATION → PLAY)
- [x] Registry Data 전송 (dimension_type, worldgen/biome, damage_type 등 21개)
- [x] Known Packs 교환
- [x] Login (Play) 패킷 전송 (0x30)
- [x] Game Event (0x26, reason=13), Set Center Chunk (0x5C)
- [x] Chunk Data and Update Light (0x2C) — 평탄 월드 (7x7 청크)
- [x] Chunk Batch Start/Finished
- [x] Synchronize Player Position (0x46)
- [x] Fat JAR 빌드 (build/libs/minecraft-server-1.0-SNAPSHOT.jar, 9.2MB)
- [ ] 클라이언트 접속 테스트 → 평탄한 땅이 보이는지 확인 (수동 테스트 필요)

#### Phase 2 추가 파일
- `network/RegistryDataProvider.kt` — NbtWriter + 21개 레지스트리 전송
- `world/generator/FlatChunkGenerator.kt` — 평탄 월드 청크 생성 (bedrock/dirt/grass_block)

### Phase 3 — Region 멀티스레드 ❌ 미착수
### Phase 4 — Entity & 플레이어 ❌ 미착수
### Phase 5 — 플러그인 API ❌ 미착수

## 프로토콜 레퍼런스 (1.21.11 / protocol 774)

### 패킷 흐름
```
LOGIN:
  S->C: Login Success (0x02)
  C->S: Login Acknowledged (0x03)

CONFIGURATION:
  S->C: Known Packs (0x0E)
  C->S: Known Packs (0x07)
  S->C: Registry Data (0x07) x 21
  S->C: Finish Configuration (0x03)
  C->S: Acknowledge Finish Configuration (0x03)

PLAY:
  S->C: Login Play (0x30)
  S->C: Player Abilities (0x3E)
  S->C: Set Held Item (0x67)
  S->C: Set Default Spawn Position (0x5F)
  S->C: Game Event (0x26) reason=13
  S->C: Set Center Chunk (0x5C)
  S->C: Chunk Batch Start (0x0C)
  S->C: Chunk Data (0x2C) x N
  S->C: Chunk Batch Finished (0x0B)
  S->C: Synchronize Player Position (0x46)
  C->S: Confirm Teleportation (0x00)
```

### 주요 패킷 ID (Play, S->C)
| 패킷 | ID |
|------|----|
| Chunk Batch Finished | 0x0B |
| Chunk Batch Start | 0x0C |
| Game Event | 0x26 |
| Chunk Data and Update Light | 0x2C |
| Login (Play) | 0x30 |
| Player Abilities | 0x3E |
| Synchronize Player Position | 0x46 |
| Set Center Chunk | 0x5C |
| Set Default Spawn Position | 0x5F |
| Set Held Item | 0x67 |

### 1.21.11 vs 1.21.4 주요 변경점
- 패킷 ID 대부분 +1~+8 시프트
- Login (Play)에 `seaLevel` 필드 추가
- Chunk Data heightmaps: NBT → VarInt-prefixed typed array
- 새 레지스트리: dialog, test_environment, test_instance, chicken/cow/pig_variant, wolf_sound_variant
- 새 시스템: Dialog, Waypoints, Debug packets

## 빌드 & 실행

### JAR 빌드
```bash
export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.10.7-hotspot"
export PATH="$JAVA_HOME/bin:$PATH"
cd /c/Users/enbraining/Projects/minecraft-server
./gradlew clean jar
```

### 실행 (JAR)
```cmd
cd C:\Users\enbraining\Projects\minecraft-server
"C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot\bin\java" --enable-preview -jar build\libs\minecraft-server-1.0-SNAPSHOT.jar
```

### 실행 (Gradle)
```bash
./gradlew run
```

### 접속 테스트
1. Minecraft 1.21.11 클라이언트 실행
2. 멀티플레이어 → 서버 추가 → `localhost`
3. 서버 목록에 "A Kotlin Minecraft Server" 표시 확인
4. 접속 → 평탄한 월드 확인

## 주의사항
- 모든 월드 상태 변경은 해당 Region의 Coroutine Context 안에서만
- `runBlocking` 사용 금지
- 레드스톤 엔진은 `ServerDispatchers.redstone`에서만 실행
