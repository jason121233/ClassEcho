param(
    [string]$Destination = (Join-Path $PSScriptRoot '..\app\src\main\assets\bundled-models'),
    # all = 0.5B + 1.5B（全量版）；slim = 只下 0.5B（精简版，1.5B 由 App 内下载）
    [ValidateSet('all', 'slim')]
    [string]$LlmSet = 'all'
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

# 从源码构建带内置模型的 APK 时使用。
# 总下载量约 808 MB；不运行本脚本也能编译，App 首次使用时会按需下载模型。
$models = @(
    @{
        Name  = 'sherpa-onnx-x-asr-960ms-streaming-zipformer-transducer-zh-en-punct-int8-2026-06-05'
        Base  = 'https://www.modelscope.cn/api/v1/models/bujidc/sherpa-onnx-x-asr-960ms-streaming-zipformer-transducer-zh-en-punct-int8-2026-06-05/repo?Revision=master&FilePath='
        Files = @(
            @{ Name = 'encoder.int8.onnx'; Size = 155276576 },
            @{ Name = 'decoder.onnx'; Size = 11309084 },
            @{ Name = 'joiner.int8.onnx'; Size = 2581422 },
            @{ Name = 'tokens.txt'; Size = 58806 }
        )
    },
    @{
        Name  = 'sherpa-onnx-nemotron-3.5-asr-streaming-0.6b-320ms-int8-2026-06-11'
        Base  = 'https://huggingface.co/csukuangfj2/sherpa-onnx-nemotron-3.5-asr-streaming-0.6b-320ms-int8-2026-06-11/resolve/main/'
        Files = @(
            @{ Name = 'encoder.int8.onnx'; Size = 657546168 },
            @{ Name = 'decoder.int8.onnx'; Size = 14978075 },
            @{ Name = 'joiner.int8.onnx'; Size = 9504438 },
            @{ Name = 'tokens.txt'; Size = 131440 }
        )
    }
)

foreach ($model in $models) {
    $dir = Join-Path $Destination $model.Name
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    foreach ($file in $model.Files) {
        $out = Join-Path $dir $file.Name
        if ((Test-Path -LiteralPath $out) -and ((Get-Item -LiteralPath $out).Length -eq $file.Size)) {
            Write-Host "skip  $($model.Name)/$($file.Name)"
            continue
        }
        $url = $model.Base + $file.Name
        Write-Host "fetch $($model.Name)/$($file.Name)"
        Invoke-WebRequest -Uri $url -OutFile $out
        $actual = (Get-Item -LiteralPath $out).Length
        if ($actual -ne $file.Size) {
            throw "size mismatch: $out expected=$($file.Size) actual=$actual"
        }
    }
}

Write-Host "done: $Destination"

# ===== 本地 LLM：0.5B / 1.5B GGUF（随 APK 内置，可在设置里切换） =====
$llmDestination = Join-Path $PSScriptRoot '..\app\src\main\assets\bundled-llm'
New-Item -ItemType Directory -Force -Path $llmDestination | Out-Null
$llmModels = @(
    @{
        Name = 'qwen2.5-0.5b-instruct-q4_k_m.gguf'
        Url  = 'https://hf-mirror.com/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf'
        Size = 491400032
    },
    @{
        Name = 'qwen2.5-1.5b-instruct-q4_k_m.gguf'
        Url  = 'https://hf-mirror.com/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf'
        Size = 1117320736
    }
)
if ($LlmSet -eq 'slim') {
    $llmModels = $llmModels | Where-Object { $_.Name -like 'qwen2.5-0.5b-*' }
}
foreach ($model in $llmModels) {
    $out = Join-Path $llmDestination $model.Name
    if ((Test-Path -LiteralPath $out) -and ((Get-Item -LiteralPath $out).Length -eq $model.Size)) {
        Write-Host "skip  llm/$($model.Name)"
        continue
    }
    Write-Host "fetch llm/$($model.Name)"
    Invoke-WebRequest -Uri $model.Url -OutFile $out
    $actual = (Get-Item -LiteralPath $out).Length
    if ($actual -ne $model.Size) {
        throw "size mismatch: $out expected=$($model.Size) actual=$actual"
    }
}
Write-Host "done: $llmDestination"
