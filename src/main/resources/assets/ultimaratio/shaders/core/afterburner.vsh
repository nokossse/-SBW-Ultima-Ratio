#version 150

in vec3 Position;

uniform mat4 ProjMat;
uniform mat4 Local;

out vec3 localPos;

void main() {
    localPos = Position;
    gl_Position = ProjMat * Local * vec4(Position, 1.0);
}
